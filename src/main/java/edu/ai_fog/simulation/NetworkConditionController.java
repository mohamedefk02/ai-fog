package edu.ai_fog.simulation;

import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.core.SimEntity;
import org.cloudbus.cloudsim.core.SimEvent;
import org.cloudbus.cloudsim.core.CloudSimTags;
import org.fog.entities.FogDevice;

import java.util.List;

/** Changes an actual FogDevice uplink during the run to model a congested link. */
public final class NetworkConditionController extends SimEntity {
    private enum EventTag implements CloudSimTags { APPLY_PROFILE }
    private final List<FogDevice> devices;
    private final boolean severe;

    public NetworkConditionController(List<FogDevice> devices, boolean severe) {
        super("network-condition-controller");
        this.devices = devices;
        this.severe = severe;
    }

    @Override public void startEntity() {
        // Sensor's upstream default startup delay is 50 simulation seconds.
        // Start after arrivals begin so task traffic sees the congestion window.
        send(getId(), 60.0, EventTag.APPLY_PROFILE, 1);
    }

    @Override public void processEvent(SimEvent event) {
        if (event.getTag() != EventTag.APPLY_PROFILE) return;
        int stage = (Integer) event.getData();
        FogDevice node = devices.stream().filter(d -> "fog-b".equals(d.getName())).findFirst().orElseThrow();
        double latency;
        double bandwidth;
        if (stage == 1) {
            latency = severe ? 0.50 : 0.25;
            bandwidth = severe ? 4_000 : 12_000;
            send(getId(), 20.0, EventTag.APPLY_PROFILE, 2);
        } else {
            latency = severe ? 0.18 : 0.06;
            bandwidth = 60_000;
        }
        node.setUplinkLatency(latency);
        node.setUplinkBandwidth(bandwidth);
        SimulationMetrics.networkCondition(CloudSim.clock(), node.getName(), latency, bandwidth);
        System.out.printf("NETWORK time_s=%.3f node=%s latency_ms=%.1f uplink_Bps=%.0f%n",
                CloudSim.clock(), node.getName(), latency * 1_000, bandwidth);
    }

    @Override public void shutdownEntity() { }
}
