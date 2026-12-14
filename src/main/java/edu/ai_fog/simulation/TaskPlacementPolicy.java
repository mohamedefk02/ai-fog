package edu.ai_fog.simulation;

import edu.ai_fog.decision.DecisionEngine;
import edu.ai_fog.decision.GeminiDecisionEngine;
import edu.ai_fog.decision.PlacementAdvisor;
import edu.ai_fog.security.SecureDecisionEngineClient;
import org.fog.application.AppModule;
import org.fog.application.Application;
import org.fog.entities.FogDevice;
import org.fog.placement.ModulePlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Uses the upstream ModulePlacement hook to place each workload-class module. */
public final class TaskPlacementPolicy extends ModulePlacement {
    private final String strategy;
    private final String scenario;
    private final List<TaskProfile> profiles;
    private final PlacementAdvisor advisor;
    private final Map<String, FogDevice> devicesByName = new LinkedHashMap<>();
    private final Map<Integer, FogDevice> devicesById = new HashMap<>();
    private final Map<String, Double> reservedMips = new HashMap<>();
    private final Map<String, Long> reservedRam = new HashMap<>();
    private final Map<String, double[]> linkState = new HashMap<>();

    public TaskPlacementPolicy(List<FogDevice> devices, Application application,
                               List<TaskProfile> profiles, String strategy, String scenario) {
        this.strategy = strategy;
        this.scenario = scenario;
        this.profiles = profiles;
        String apiKey = System.getenv("GEMINI_API_KEY");
        String model = System.getenv().getOrDefault("GEMINI_MODEL", "gemini-decision-1");
        DecisionEngine engine = "true".equalsIgnoreCase(System.getenv("AI_FOG_SECURE_GATEWAY"))
                ? new SecureDecisionEngineClient() : new GeminiDecisionEngine(apiKey, model);
        this.advisor = new PlacementAdvisor(engine);
        setFogDevices(devices);
        setApplication(application);
        setModuleToDeviceMap(new HashMap<>());
        setDeviceToModuleMap(new HashMap<>());
        setModuleInstanceCountMap(new HashMap<>());
        for (FogDevice device : devices) {
            devicesByName.put(device.getName(), device);
            devicesById.put(device.getId(), device);
            reservedMips.put(device.getName(), 0.0);
            reservedRam.put(device.getName(), 0L);
            linkState.put(device.getName(), new double[]{device.getUplinkLatency(), device.getUplinkBandwidth()});
        }
        mapModules();
    }

    @Override
    protected void mapModules() {
        for (AppModule module : getApplication().getModules()) {
            TaskProfile task = profiles.stream().filter(p -> p.module().equals(module.getName()))
                    .findFirst().orElseThrow(() -> new IllegalStateException("No task profile for " + module.getName()));
            FogDevice source = devicesByName.get(task.sourceNode());
            DecisionEngine.TaskState taskState = new DecisionEngine.TaskState(task.id(), task.tupleCpuLength(),
                    task.moduleMips(), task.ramMb(), task.inputBytes(), task.deadlineMs(), task.sensitive(), task.sourceNode());
            List<DecisionEngine.Candidate> candidates = candidateStates(task, source);
            List<DecisionEngine.Candidate> feasible = candidates.stream()
                    .filter(c -> c.available() && (!task.sensitive() || c.trusted())
                            && c.availableMips() >= task.moduleMips() && c.availableRamMb() >= task.ramMb()
                            && c.estimatedCompletionMs() <= task.deadlineMs()).toList();
            List<String> validActions = new ArrayList<>();
            feasible.forEach(c -> validActions.add(c.id()));
            validActions.add(PlacementAdvisor.DEFER);

            DecisionEngine.DecisionResult result = advisor.decide(strategy, taskState, candidates);
            FogDevice destination = devicesByName.get(result.selectedNode());
            if (destination != null) {
                if (!createModuleInstanceOnDevice(module, destination)) {
                    SimulationMetrics.violation();
                } else {
                    reservedMips.merge(destination.getName(), (double) task.moduleMips(), Double::sum);
                    reservedRam.merge(destination.getName(), (long) task.ramMb(), Long::sum);
                }
            }
            SimulationMetrics.decision(task, feasible, validActions, result);
        }
    }

    private List<DecisionEngine.Candidate> candidateStates(TaskProfile task, FogDevice source) {
        List<DecisionEngine.Candidate> result = new ArrayList<>();
        for (FogDevice device : getFogDevices()) {
            NodeConfig node = NodeConfig.forName(device.getName(), scenario);
            double totalMips = device.getHost().getTotalMips();
            long totalRam = device.getHost().getRamProvisioner().getRam();
            double availableMips = totalMips - reservedMips.get(device.getName());
            long availableRam = totalRam - reservedRam.get(device.getName());
            double latencyMs = pathLatencyMs(source, device);
            double bandwidth = pathBandwidth(source, device);
            double transferMs = task.inputBytes() / Math.max(bandwidth, 1) * 1_000.0;
            // AppModule executes at its configured MIPS in iFogSim's TupleScheduler;
            // the node MIPS value is a hard admission limit, not a per-task speedup.
            double cpuMs = task.tupleCpuLength() / Math.max(task.moduleMips(), 1) * 1_000.0;
            double estimate = latencyMs + transferMs + cpuMs;
            result.add(new DecisionEngine.Candidate(device.getName(), availableMips, availableRam,
                    estimate, latencyMs, bandwidth, node.trusted, node.available));
        }
        return result;
    }

    private double pathLatencyMs(FogDevice source, FogDevice destination) {
        if (source.getId() == destination.getId()) return 0;
        if ("cloud".equals(destination.getName())) return source.getUplinkLatency() * 1_000.0;
        if ("cloud".equals(source.getName())) return destination.getUplinkLatency() * 1_000.0;
        return (source.getUplinkLatency() + destination.getUplinkLatency()) * 1_000.0;
    }

    private double pathBandwidth(FogDevice source, FogDevice destination) {
        if (source.getId() == destination.getId()) return Double.MAX_VALUE;
        return Math.min(source.getUplinkBandwidth(), destination.getUplinkBandwidth());
    }

    private record NodeConfig(boolean available, boolean trusted) {
        static NodeConfig forName(String name, String scenario) {
            boolean available = !"no-feasible".equals(scenario)
                    && !("fog-a-down".equals(scenario) && "fog-a".equals(name));
            boolean trusted = !("untrusted-b".equals(scenario) && "fog-b".equals(name));
            return new NodeConfig(available, trusted);
        }
    }
}
