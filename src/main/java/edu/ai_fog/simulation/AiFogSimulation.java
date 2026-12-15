package edu.ai_fog.simulation;

import edu.ai_fog.decision.AiDecisionException;
import org.cloudbus.cloudsim.Host;
import org.cloudbus.cloudsim.Log;
import org.cloudbus.cloudsim.Pe;
import org.cloudbus.cloudsim.Storage;
import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.power.PowerHost;
import org.cloudbus.cloudsim.provisioners.RamProvisionerSimple;
import org.cloudbus.cloudsim.sdn.overbooking.BwProvisionerOverbooking;
import org.cloudbus.cloudsim.sdn.overbooking.PeProvisionerOverbooking;
import org.fog.application.AppEdge;
import org.fog.application.AppLoop;
import org.fog.application.Application;
import org.fog.application.selectivity.FractionalSelectivity;
import org.fog.entities.Actuator;
import org.fog.entities.FogBroker;
import org.fog.entities.FogDevice;
import org.fog.entities.FogDeviceCharacteristics;
import org.fog.entities.Sensor;
import org.fog.entities.Tuple;
import org.fog.policy.AppModuleAllocationPolicy;
import org.fog.scheduler.StreamOperatorScheduler;
import org.fog.utils.Config;
import org.fog.utils.FogLinearPowerModel;
import org.fog.utils.FogUtils;
import org.fog.utils.TimeKeeper;
import org.fog.utils.distribution.DeterministicDistribution;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Small reproducible Fog/Cloud application with placement at ModulePlacement. */
public final class AiFogSimulation {
    private AiFogSimulation() { }

    public static void main(String[] args) throws Exception {
        String strategy = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "heuristic";
        String scenario = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "baseline";
        int run = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        long seed = args.length > 3 ? Long.parseLong(args[3]) : 42L;
        if (!List.of("cloud", "heuristic", "ai", "oracle", "local-search", "ai-global").contains(strategy))
            throw new IllegalArgumentException("strategy must be cloud, heuristic, ai, oracle, local-search or ai-global");
        if (!List.of("baseline", "high-latency", "scarce", "untrusted-b", "fog-a-down", "congested", "high-load", "high-risk-b", "no-feasible").contains(scenario))
            throw new IllegalArgumentException("Unknown scenario: " + scenario);

        Path output = Path.of(System.getProperty("aiFog.output", "results"));
        SimulationMetrics.initialize(strategy, scenario, run, seed, output);
        double arrivalScale = "high-load".equals(scenario) ? 0.5 : 1.0;
        List<TaskProfile> tasks = jitterArrivals(TaskProfile.standard(arrivalScale), seed);
        TaskProfiles.set(tasks);

        Log.disable();
        CloudSim.init(1, Calendar.getInstance(), false);
        Config.MAX_SIMULATION_TIME = 180;
        String appId = "ai_fog";
        FogBroker broker = new FogBroker("ai-fog-broker");
        Application app = createApplication(appId, broker.getId(), tasks);
        app.setUserId(broker.getId());

        List<FogDevice> devices = createDevices(scenario);
        new ResourceMetricsSampler(devices, 1.0);
        List<Sensor> sensors = new ArrayList<>();
        List<Actuator> actuators = new ArrayList<>();
        addTaskEndpoints(tasks, broker.getId(), appId, devices, sensors, actuators);

        new NetworkConditionController(devices, "congested".equals(scenario)
                || "high-latency".equals(scenario));
        MetricsController controller = new MetricsController("ai-fog-controller",
                devices, sensors, actuators, tasks);
        TaskPlacementPolicy placement;
        try {
            placement = new TaskPlacementPolicy(devices, app, tasks, strategy, scenario);
        } catch (AiDecisionException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.err.println("AI-only mode: no heuristic fallback is applied; simulation aborted.");
            System.exit(2);
            return;
        }
        controller.submitApplication(app, 0, placement);
        TimeKeeper.getInstance().setSimulationStartTime(System.currentTimeMillis());
        CloudSim.terminateSimulation(Config.MAX_SIMULATION_TIME);

        boolean aiStrategy = "ai".equals(strategy) || "ai-global".equals(strategy);
        System.out.printf("RUN strategy=%s scenario=%s run=%d seed=%d tasks=%d api=%s%n",
                strategy, scenario, run, seed, tasks.size(),
                !aiStrategy ? "none"
                        : "true".equalsIgnoreCase(System.getenv("AI_FOG_SECURE_GATEWAY")) ? "secure-gateway"
                        : System.getenv().containsKey("GEMINI_API_KEY") ? "configured-direct" : "not-configured");
        double simulationEnd = CloudSim.startSimulation();
        SimulationMetrics.write(devices, tasks, simulationEnd);
        CloudSim.stopSimulation();
        System.out.printf("DONE strategy=%s scenario=%s run=%d sim_clock_s=%.3f loops=%s output=%s%n",
                strategy, scenario, run, simulationEnd, TimeKeeper.getInstance().getLoopIdToCurrentNum(), output.toAbsolutePath());
    }

    private static List<TaskProfile> jitterArrivals(List<TaskProfile> base, long seed) {
        Random random = new Random(seed);
        return base.stream().map(p -> new TaskProfile(p.id(), p.module(), p.sensorType(), p.actuatorType(),
                p.sourceNode(), p.moduleMips(), p.ramMb(), p.tupleCpuLength(), p.inputBytes(),
                p.deadlineMs(), p.sensitive(), p.arrivalSeconds() * (0.95 + random.nextDouble() * 0.10))).toList();
    }

    private static Application createApplication(String appId, int userId, List<TaskProfile> tasks) {
        Application app = Application.createApplication(appId, userId);
        List<AppLoop> loops = new ArrayList<>();
        for (TaskProfile task : tasks) {
            app.addAppModule(task.module(), task.ramMb(), task.moduleMips(), 10_000);
            app.addAppEdge(task.sensorType(), task.module(), task.tupleCpuLength(),
                    task.inputBytes(), "INPUT_" + task.id(), Tuple.UP, AppEdge.SENSOR);
            app.addAppEdge(task.module(), task.actuatorType(), 100, 256,
                    "DONE_" + task.id(), Tuple.DOWN, AppEdge.ACTUATOR);
            // Sensor.transmit() assigns the emitted tuple the Sensor tuple type (sensorType).
            app.addTupleMapping(task.module(), task.sensorType(), "DONE_" + task.id(),
                    new FractionalSelectivity(1.0));
            loops.add(new AppLoop(List.of(task.sensorType(), task.module(), task.actuatorType())));
        }
        app.setLoops(loops);
        return app;
    }

    private static void addTaskEndpoints(List<TaskProfile> tasks, int userId, String appId,
                                         List<FogDevice> devices, List<Sensor> sensors,
                                         List<Actuator> actuators) {
        for (TaskProfile task : tasks) {
            FogDevice gateway = devices.stream().filter(d -> d.getName().equals(task.sourceNode())).findFirst().orElseThrow();
            Sensor sensor = new TaskSensor("iot-" + task.id(), task.sensorType(), userId, appId,
                    new DeterministicDistribution(task.arrivalSeconds()));
            sensor.setGatewayDeviceId(gateway.getId());
            sensor.setLatency(0.002);
            sensors.add(sensor);
            Actuator actuator = new Actuator("actuator-" + task.id(), userId, appId, task.actuatorType());
            actuator.setGatewayDeviceId(gateway.getId());
            actuator.setLatency(0.001);
            actuators.add(actuator);
        }
    }

    private static List<FogDevice> createDevices(String scenario) throws Exception {
        boolean scarce = "scarce".equals(scenario);
        double latencyScale = "high-latency".equals(scenario) ? 3.0 : 1.0;
        FogDevice cloud = createDevice("cloud", 12_000, 16_384, 1_000_000, 1_000_000,
                0, 0.0, 0.02, 0.01);
        cloud.setParentId(-1);
        FogDevice fogA = createDevice("fog-a", scarce ? 600 : 2_500,
                scarce ? 512 : 2_048, 100_000, 100_000, 1, 0.0, 40, 25);
        fogA.setParentId(cloud.getId());
        fogA.setUplinkLatency(0.020 * latencyScale);
        FogDevice fogB = createDevice("fog-b", scarce ? 800 : 1_800,
                scarce ? 512 : 1_536, 60_000, 60_000, 1, 0.0, 35, 20);
        fogB.setParentId(cloud.getId());
        fogB.setUplinkLatency(0.060 * latencyScale);
        FogDevice fogC = createDevice("fog-c", scarce ? 700 : 2_000,
                scarce ? 512 : 1_536, 80_000, 80_000, 1, 0.0, 38, 22);
        fogC.setParentId(cloud.getId());
        fogC.setUplinkLatency(0.035 * latencyScale);
        return new ArrayList<>(List.of(cloud, fogA, fogB, fogC));
    }

    private static FogDevice createDevice(String name, long mips, int ram, long uplink,
                                          long downlink, int level, double ratePerMips,
                                          double busyPower, double idlePower) throws Exception {
        List<Pe> processingElements = new ArrayList<>();
        processingElements.add(new Pe(0, new PeProvisionerOverbooking(mips)));
        int hostId = FogUtils.generateEntityId();
        PowerHost host = new PowerHost(hostId, new RamProvisionerSimple(ram),
                new BwProvisionerOverbooking(10_000), 1_000_000, processingElements,
                new StreamOperatorScheduler(processingElements), new FogLinearPowerModel(busyPower, idlePower));
        List<Host> hosts = new ArrayList<>();
        hosts.add(host);
        FogDeviceCharacteristics characteristics = new FogDeviceCharacteristics("x86", "Linux", "Xen",
                host, 10.0, 3.0, 0.05, 0.001, 0.0);
        TaskFogDevice device = new TaskFogDevice(name, characteristics,
                new AppModuleAllocationPolicy(hosts), new LinkedList<Storage>(), 10,
                uplink, downlink, 0.0, ratePerMips);
        device.setLevel(level);
        return device;
    }
}

final class TaskSensor extends Sensor {
    TaskSensor(String name, String tupleType, int userId, String appId,
               org.fog.utils.distribution.Distribution distribution) {
        super(name, tupleType, userId, appId, distribution);
    }

}
