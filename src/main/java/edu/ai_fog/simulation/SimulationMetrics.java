package edu.ai_fog.simulation;

import edu.ai_fog.decision.DecisionEngine;
import org.cloudbus.cloudsim.core.CloudSim;
import org.fog.entities.Actuator;
import org.fog.entities.FogDevice;
import org.fog.utils.Config;
import org.fog.utils.NetworkUsageMonitor;
import org.fog.utils.TimeKeeper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-process metrics and CSV output. One simulation is run in each JVM. */
public final class SimulationMetrics {
    private static final List<DecisionRow> DECISIONS = new ArrayList<>();
    private static final Map<String, Completion> COMPLETIONS = new LinkedHashMap<>();
    private static final List<String> NETWORK_EVENTS = new ArrayList<>();
    private static final Map<String, Integer> PLACED_MODULES = new LinkedHashMap<>();
    private static final Map<String, Double> PLACED_MIPS = new LinkedHashMap<>();
    private static int constraintViolations;
    private static double cpuUtilizationSampleTotal;
    private static double ramUtilizationSampleTotal;
    private static long resourceSampleCount;
    private static int sampledDeviceCount;
    private static String strategy = "";
    private static String scenario = "";
    private static int run;
    private static long seed;
    private static Path output = Path.of("results");

    private SimulationMetrics() { }

    public static void initialize(String selectedStrategy, String selectedScenario,
                                  int runNumber, long randomSeed, Path outputPath) {
        strategy = selectedStrategy;
        scenario = selectedScenario;
        run = runNumber;
        seed = randomSeed;
        output = outputPath;
        DECISIONS.clear(); COMPLETIONS.clear(); NETWORK_EVENTS.clear();
        PLACED_MODULES.clear(); PLACED_MIPS.clear(); constraintViolations = 0;
        cpuUtilizationSampleTotal = 0;
        ramUtilizationSampleTotal = 0;
        resourceSampleCount = 0;
        sampledDeviceCount = 0;
    }

    public static void decision(TaskProfile task, List<DecisionEngine.Candidate> candidates,
                                List<String> actions, DecisionEngine.DecisionResult result) {
        DECISIONS.add(new DecisionRow(task, String.join("|", actions), result));
        if (!"defer".equals(result.selectedNode())) {
            PLACED_MODULES.merge(result.selectedNode(), 1, Integer::sum);
            PLACED_MIPS.merge(result.selectedNode(), (double) task.moduleMips(), Double::sum);
        }
        System.out.printf("DECISION task=%s selected=%s model=%s valid=%s fallback=%s response_ms=%.3f reason=%s%n",
                task.id(), result.selectedNode(), result.model(), result.valid(), result.fallback(),
                result.responseTimeMs(), result.reason().replace('\n', ' '));
    }

    public static void violation() { constraintViolations++; }

    public static void sampleResources(List<FogDevice> devices) {
        if (devices.isEmpty()) return;
        for (FogDevice device : devices) {
            cpuUtilizationSampleTotal += device.getHost().getUtilizationOfCpu();
            ramUtilizationSampleTotal += (double) device.getHost().getRamProvisioner().getUsedRam()
                    / Math.max(1, device.getHost().getRamProvisioner().getRam());
        }
        sampledDeviceCount = devices.size();
        resourceSampleCount++;
    }

    public static void networkCondition(double simulationSeconds, String node,
                                        double latencySeconds, double bandwidthBytesPerSecond) {
        NETWORK_EVENTS.add(String.format(java.util.Locale.ROOT, "%.3f,%s,%.6f,%.2f",
                simulationSeconds, node, latencySeconds, bandwidthBytesPerSecond));
    }

    public static void completed(String taskId, double completionMs, long deadlineMs) {
        Completion c = COMPLETIONS.computeIfAbsent(taskId, k -> new Completion());
        c.count++;
        c.totalMs += completionMs;
        if (completionMs <= deadlineMs) c.onTime++;
    }

    public static void write(List<FogDevice> devices, List<TaskProfile> tasks, double simulationEndSeconds) {
        try {
            Files.createDirectories(output);
            appendDecisions();
            appendNetworkConditions();
            appendMetrics(devices, tasks, simulationEndSeconds);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write experiment metrics to " + output, e);
        }
    }

    private static void appendDecisions() throws IOException {
        Path file = output.resolve("decisions.csv");
        boolean header = !Files.exists(file) || Files.size(file) == 0;
        StringBuilder b = new StringBuilder();
        if (header) b.append("strategy,scenario,run,seed,task,valid_actions,selected_node,reason,model,response_ms,response_valid,fallback\n");
        for (DecisionRow row : DECISIONS) {
            DecisionEngine.DecisionResult d = row.result;
            b.append(csv(strategy)).append(',').append(csv(scenario)).append(',').append(run).append(',')
                    .append(seed).append(',').append(csv(row.task.id())).append(',')
                    .append(csv(row.actions)).append(',').append(csv(d.selectedNode())).append(',')
                    .append(csv(d.reason())).append(',').append(csv(d.model())).append(',')
                    .append(String.format(java.util.Locale.ROOT, "%.3f", d.responseTimeMs())).append(',')
                    .append(d.valid()).append(',').append(d.fallback()).append('\n');
        }
        Files.writeString(file, b, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void appendNetworkConditions() throws IOException {
        Path file = output.resolve("network_conditions.csv");
        boolean header = !Files.exists(file) || Files.size(file) == 0;
        StringBuilder b = new StringBuilder();
        if (header) b.append("strategy,scenario,run,simulation_time_s,node,uplink_latency_s,uplink_bandwidth_bytes_s\n");
        for (String event : NETWORK_EVENTS) b.append(csv(strategy)).append(',').append(csv(scenario))
                .append(',').append(run).append(',').append(event).append('\n');
        Files.writeString(file, b, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void appendMetrics(List<FogDevice> devices, List<TaskProfile> tasks,
                                      double simulationEndSeconds) throws IOException {
        Path file = output.resolve("metrics.csv");
        boolean header = !Files.exists(file) || Files.size(file) == 0;
        StringBuilder b = new StringBuilder();
        if (header) b.append("strategy,scenario,run,seed,completed_tasks,deadline_satisfaction_pct,avg_completion_ms,network_monitor_units_per_s,network_monitor_units_raw,avg_cpu_utilization,avg_ram_utilization,resource_sample_count,cloud_energy,decision_overhead_ms,end_to_end_avg_ms,deferred_tasks,constraint_violations,placed_modules,placed_mips_by_node,fallback_count,simulation_stop_s\n");
        int completed = COMPLETIONS.values().stream().mapToInt(c -> c.count).sum();
        int onTime = COMPLETIONS.values().stream().mapToInt(c -> c.onTime).sum();
        double completionTotal = COMPLETIONS.values().stream().mapToDouble(c -> c.totalMs).sum();
        double avgCompletion = completed == 0 ? 0 : completionTotal / completed;
        double deadlinePct = completed == 0 ? 0 : 100.0 * onTime / completed;
        double cloudEnergy = 0;
        for (FogDevice device : devices) {
            if ("cloud".equals(device.getName())) cloudEnergy = device.getEnergyConsumption();
        }
        double sampleDenominator = (double) resourceSampleCount * sampledDeviceCount;
        double cpu = sampleDenominator == 0 ? 0 : cpuUtilizationSampleTotal / sampleDenominator;
        double ram = sampleDenominator == 0 ? 0 : ramUtilizationSampleTotal / sampleDenominator;
        double decisionMs = DECISIONS.stream().mapToDouble(d -> d.result.responseTimeMs()).sum();
        double overheadPerTask = DECISIONS.isEmpty() ? 0 : decisionMs / DECISIONS.size();
        long deferred = DECISIONS.stream().filter(d -> "defer".equals(d.result.selectedNode())).count();
        long fallbacks = DECISIONS.stream().filter(d -> d.result.fallback()).count();
        double networkRaw = NetworkUsageMonitor.getNetworkUsage();
        double simTime = simulationEndSeconds;
        b.append(csv(strategy)).append(',').append(csv(scenario)).append(',').append(run).append(',').append(seed).append(',')
                .append(completed).append(',').append(String.format(java.util.Locale.ROOT, "%.4f", deadlinePct)).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.4f", avgCompletion)).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.4f", networkRaw / Math.max(simTime, 1e-9))).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.4f", networkRaw)).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.6f", cpu)).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.6f", ram)).append(',')
                .append(resourceSampleCount).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.4f", cloudEnergy)).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.4f", overheadPerTask)).append(',')
                .append(String.format(java.util.Locale.ROOT, "%.4f", avgCompletion + overheadPerTask)).append(',')
                .append(deferred).append(',').append(constraintViolations).append(',')
                .append(csv(mapJson(PLACED_MODULES))).append(',').append(csv(mapJson(PLACED_MIPS))).append(',')
                .append(fallbacks).append(',').append(String.format(java.util.Locale.ROOT, "%.4f", simTime)).append('\n');
        Files.writeString(file, b, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static String mapJson(Map<String, ? extends Number> values) {
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<String, ? extends Number> e : values.entrySet()) {
            if (b.length() > 1) b.append(';');
            b.append(e.getKey()).append(':').append(e.getValue());
        }
        return b.append('}').toString();
    }

    private static String csv(String value) {
        String v = value == null ? "" : value;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    private static final class Completion { int count; int onTime; double totalMs; }
    private record DecisionRow(TaskProfile task, String actions, DecisionEngine.DecisionResult result) { }
}
