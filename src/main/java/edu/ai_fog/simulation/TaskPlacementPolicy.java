package edu.ai_fog.simulation;

import edu.ai_fog.decision.AiDecisionException;
import edu.ai_fog.decision.DecisionEngine;
import edu.ai_fog.decision.GeminiDecisionEngine;
import edu.ai_fog.decision.GeminiGlobalDecisionEngine;
import edu.ai_fog.decision.GlobalDecisionEngine;
import edu.ai_fog.decision.GlobalPlanner;
import edu.ai_fog.decision.PlacementAdvisor;
import edu.ai_fog.security.SecureDecisionEngineClient;
import edu.ai_fog.security.SecureGlobalDecisionEngineClient;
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
    private final GlobalDecisionEngine globalEngine;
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
        String customPrompt = System.getenv("AI_FOG_SYSTEM_PROMPT");
        boolean secure = "true".equalsIgnoreCase(System.getenv("AI_FOG_SECURE_GATEWAY"));
        DecisionEngine engine = secure ? new SecureDecisionEngineClient()
                : new GeminiDecisionEngine(apiKey, model, customPrompt);
        this.advisor = new PlacementAdvisor(engine);
        this.globalEngine = "ai-global".equals(strategy)
                ? (secure ? new SecureGlobalDecisionEngineClient()
                        : new GeminiGlobalDecisionEngine(apiKey, model, customPrompt))
                : null;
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
        if (isGlobalStrategy(strategy)) {
            mapModulesGlobally();
            return;
        }
        for (AppModule module : getApplication().getModules()) {
            TaskProfile task = profileFor(module);
            FogDevice source = devicesByName.get(task.sourceNode());
            DecisionEngine.TaskState taskState = new DecisionEngine.TaskState(task.id(), task.tupleCpuLength(),
                    task.moduleMips(), task.ramMb(), task.inputBytes(), task.deadlineMs(), task.sensitive(), task.sourceNode());
            List<DecisionEngine.Candidate> candidates = candidateStates(task, source);
            List<DecisionEngine.Candidate> feasible = feasible(candidates, task);
            List<String> validActions = actions(feasible);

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

    private void mapModulesGlobally() {
        List<AppModule> modules = getApplication().getModules();
        Map<String, TaskProfile> profileByModule = new LinkedHashMap<>();
        Map<String, List<DecisionEngine.Candidate>> feasibleByTask = new LinkedHashMap<>();
        Map<String, List<String>> actionsByTask = new LinkedHashMap<>();
        Map<String, GlobalPlanner.Node> nodes = new LinkedHashMap<>();
        for (FogDevice device : getFogDevices()) {
            NodeConfig config = NodeConfig.forName(device.getName(), scenario);
            nodes.put(device.getName(), new GlobalPlanner.Node(device.getName(),
                    device.getHost().getTotalMips(),
                    device.getHost().getRamProvisioner().getRam(),
                    config.trusted(), config.available(), config.failureRisk()));
        }
        List<GlobalPlanner.Task> tasks = new ArrayList<>();
        for (AppModule module : modules) {
            TaskProfile task = profileFor(module);
            FogDevice source = devicesByName.get(task.sourceNode());
            List<DecisionEngine.Candidate> candidates = candidateStates(task, source);
            List<DecisionEngine.Candidate> feasible = feasible(candidates, task);
            profileByModule.put(module.getName(), task);
            feasibleByTask.put(task.id(), feasible);
            actionsByTask.put(task.id(), actions(feasible));
            tasks.add(new GlobalPlanner.Task(task.id(), task.sourceNode(), task.moduleMips(),
                    task.ramMb(), task.deadlineMs(), task.sensitive(), 1.0, candidates));
        }

        GlobalPlanner planner = new GlobalPlanner(nodes, tasks);
        String reason;
        String model;
        double responseMs = 0;
        Map<String, String> assignment;
        if ("oracle".equals(strategy)) {
            GlobalPlanner.Plan plan = planner.oracle();
            assignment = plan.assignment();
            reason = "exhaustive static optimum";
            model = "oracle";
        } else if ("local-search".equals(strategy)) {
            GlobalPlanner.Plan plan = planner.localSearch();
            assignment = plan.assignment();
            reason = "greedy plus local search";
            model = "local-search";
        } else {
            GlobalDecisionEngine.Result result = globalEngine.choose(planner.problem());
            if (result == null) {
                throw new AiDecisionException("Global AI decision unavailable: no provider response");
            }
            if (!result.valid()) {
                String detail = result.reason() == null || result.reason().isBlank()
                        ? "invalid global response" : result.reason();
                throw new AiDecisionException("Global AI decision unavailable: " + detail);
            }
            assignment = result.assignment();
            if (assignment == null || !planner.valid(assignment)) {
                throw new AiDecisionException(
                        "Global AI decision unavailable: provider returned an infeasible assignment");
            }
            reason = result.reason();
            model = result.model();
            responseMs = result.responseTimeMs();
        }

        for (AppModule module : modules) {
            TaskProfile task = profileByModule.get(module.getName());
            String nodeId = assignment.get(task.id());
            String selected = nodeId == null ? PlacementAdvisor.DEFER : nodeId;
            DecisionEngine.DecisionResult result = new DecisionEngine.DecisionResult(
                    selected, reason, model, responseMs, true);
            FogDevice destination = devicesByName.get(selected);
            if (destination != null) {
                if (!createModuleInstanceOnDevice(module, destination)) {
                    SimulationMetrics.violation();
                } else {
                    reservedMips.merge(destination.getName(), (double) task.moduleMips(), Double::sum);
                    reservedRam.merge(destination.getName(), (long) task.ramMb(), Long::sum);
                }
            }
            SimulationMetrics.decision(task, feasibleByTask.get(task.id()),
                    actionsByTask.get(task.id()), result);
        }
    }

    private TaskProfile profileFor(AppModule module) {
        return profiles.stream().filter(p -> p.module().equals(module.getName()))
                .findFirst().orElseThrow(() -> new IllegalStateException("No task profile for " + module.getName()));
    }

    private static List<DecisionEngine.Candidate> feasible(List<DecisionEngine.Candidate> candidates,
                                                           TaskProfile task) {
        return candidates.stream()
                .filter(c -> c.available() && (!task.sensitive() || c.trusted())
                        && c.availableMips() >= task.moduleMips() && c.availableRamMb() >= task.ramMb()
                        && c.estimatedCompletionMs() <= task.deadlineMs()).toList();
    }

    private static List<String> actions(List<DecisionEngine.Candidate> feasible) {
        List<String> actions = new ArrayList<>();
        feasible.forEach(c -> actions.add(c.id()));
        actions.add(PlacementAdvisor.DEFER);
        return actions;
    }

    private static boolean isGlobalStrategy(String strategy) {
        return "oracle".equals(strategy) || "local-search".equals(strategy) || "ai-global".equals(strategy);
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
                    estimate, latencyMs, bandwidth, node.trusted, node.available, node.failureRisk));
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

    private record NodeConfig(boolean available, boolean trusted, double failureRisk) {
        static NodeConfig forName(String name, String scenario) {
            boolean available = !"no-feasible".equals(scenario)
                    && !("fog-a-down".equals(scenario) && "fog-a".equals(name));
            boolean trusted = !("untrusted-b".equals(scenario) && "fog-b".equals(name));
            double failureRisk;
            if ("no-feasible".equals(scenario)) {
                failureRisk = 1.0;
            } else {
                failureRisk = switch (name) {
                    case "cloud" -> 0.01;
                    case "fog-a" -> "fog-a-down".equals(scenario) ? 1.0
                            : ("scarce".equals(scenario) ? 0.12 : 0.04);
                    case "fog-b" -> "high-risk-b".equals(scenario) ? 0.82
                            : ("untrusted-b".equals(scenario) ? 0.45
                            : ("congested".equals(scenario) || "high-latency".equals(scenario) ? 0.38 : 0.07));
                    case "fog-c" -> "scarce".equals(scenario) ? 0.10
                            : ("high-latency".equals(scenario) ? 0.08 : 0.03);
                    default -> 0.05;
                };
            }
            return new NodeConfig(available, trusted, failureRisk);
        }
    }
}
