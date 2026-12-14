package edu.ai_fog.simulation;

import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.core.CloudSimTags;
import org.cloudbus.cloudsim.core.SimEntity;
import org.cloudbus.cloudsim.core.SimEvent;
import org.fog.entities.FogDevice;
import org.fog.utils.Config;

import java.util.List;

/** Samples host CPU and RAM throughout the simulated run for time-average metrics. */
public final class ResourceMetricsSampler extends SimEntity {
    private enum EventTag implements CloudSimTags { SAMPLE_RESOURCES }

    private final List<FogDevice> devices;
    private final double intervalSeconds;

    public ResourceMetricsSampler(List<FogDevice> devices, double intervalSeconds) {
        super("resource-metrics-sampler");
        if (intervalSeconds <= 0) throw new IllegalArgumentException("intervalSeconds must be positive");
        this.devices = List.copyOf(devices);
        this.intervalSeconds = intervalSeconds;
    }

    @Override public void startEntity() {
        send(getId(), intervalSeconds, EventTag.SAMPLE_RESOURCES);
    }

    @Override public void processEvent(SimEvent event) {
        if (event.getTag() != EventTag.SAMPLE_RESOURCES) return;
        SimulationMetrics.sampleResources(devices);
        if (CloudSim.clock() + intervalSeconds <= Config.MAX_SIMULATION_TIME) {
            send(getId(), intervalSeconds, EventTag.SAMPLE_RESOURCES);
        }
    }

    @Override public void shutdownEntity() { }
}
