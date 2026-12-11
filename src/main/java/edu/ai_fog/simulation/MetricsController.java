package edu.ai_fog.simulation;

import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.core.SimEvent;
import org.fog.entities.Actuator;
import org.fog.entities.FogDevice;
import org.fog.entities.Sensor;
import org.fog.placement.Controller;
import org.fog.utils.FogEvents;

import java.nio.file.Path;
import java.util.List;

/** Avoids upstream Controller's System.exit so metrics can be finalized cleanly. */
public final class MetricsController extends Controller {
    private final List<TaskProfile> tasks;

    public MetricsController(String name, List<FogDevice> devices, List<Sensor> sensors,
                             List<Actuator> actuators, List<TaskProfile> tasks) {
        super(name, devices, sensors, actuators);
        this.tasks = tasks;
    }

    @Override public void processEvent(SimEvent event) {
        if (event.getTag() == FogEvents.STOP_SIMULATION) {
            return;
        }
        super.processEvent(event);
    }
}
