package edu.ai_fog.simulation;

import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.core.SimEvent;
import org.fog.entities.Actuator;
import org.fog.entities.FogDevice;
import org.fog.entities.FogDeviceCharacteristics;
import org.fog.entities.Tuple;
import org.fog.utils.TimeKeeper;
import org.apache.commons.math3.util.Pair;
import org.cloudbus.cloudsim.Storage;
import org.fog.policy.AppModuleAllocationPolicy;

import java.util.LinkedList;
import java.util.List;

/** Records task completion at the same local actuator delivery point used by iFogSim. */
public final class TaskFogDevice extends FogDevice {
    public TaskFogDevice(String name, FogDeviceCharacteristics characteristics,
                         AppModuleAllocationPolicy allocationPolicy, List<Storage> storageList,
                         double schedulingInterval, double uplinkBandwidth,
                         double downlinkBandwidth, double uplinkLatency,
                         double ratePerMips) throws Exception {
        super(name, characteristics, allocationPolicy, storageList, schedulingInterval,
                uplinkBandwidth, downlinkBandwidth, uplinkLatency, ratePerMips);
    }

    @Override
    protected void processTupleArrival(SimEvent event) {
        super.processTupleArrival(event);
    }

    @Override
    protected void executeTuple(SimEvent event, String moduleName) {
        super.executeTuple(event, moduleName);
    }

    @Override
    protected void sendTupleToActuator(Tuple tuple) {
        TaskProfile profile = TaskProfiles.byModule(tuple.getSrcModuleName());
        if (profile != null) {
            for (Pair<Integer, Double> association : getAssociatedActuatorIds()) {
                Actuator actuator = (Actuator) CloudSim.getEntity(association.getFirst());
                if (actuator.getGatewayDeviceId() == getId()
                        && actuator.getActuatorType().equals(tuple.getDestModuleName())) {
                    Double start = TimeKeeper.getInstance().getEmitTimes().get(tuple.getActualTupleId());
                    if (start != null) {
                        double completedAt = CloudSim.clock() + association.getSecond();
                        SimulationMetrics.completed(profile.id(), (completedAt - start) * 1_000.0,
                                profile.deadlineMs());
                    }
                    break;
                }
            }
        }
        super.sendTupleToActuator(tuple);
    }
}

final class TaskProfiles {
    private static List<TaskProfile> profiles = List.of();
    private TaskProfiles() { }
    static void set(List<TaskProfile> all) { profiles = all; }
    static TaskProfile byModule(String module) {
        return profiles.stream().filter(p -> p.module().equals(module)).findFirst().orElse(null);
    }
}
