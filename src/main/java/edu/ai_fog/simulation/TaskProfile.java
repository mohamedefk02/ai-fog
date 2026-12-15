package edu.ai_fog.simulation;

import java.util.List;

/** A workload class represented by an iFogSim application module and sensor flow. */
public record TaskProfile(String id, String module, String sensorType, String actuatorType,
                          String sourceNode, int moduleMips, int ramMb,
                          long tupleCpuLength, long inputBytes, long deadlineMs,
                          boolean sensitive, double arrivalSeconds) {
    public static List<TaskProfile> standard(double arrivalScale) {
        return List.of(
                new TaskProfile("small", "task_small", "SENSOR_SMALL", "ACT_SMALL", "fog-c",
                        300, 256, 300, 2_048, 2_000, false, 5.0 * arrivalScale),
                new TaskProfile("compute", "task_compute", "SENSOR_COMPUTE", "ACT_COMPUTE", "fog-b",
                        1_500, 768, 30_000, 4_096, 30_000, false, 7.0 * arrivalScale),
                new TaskProfile("deadline", "task_deadline", "SENSOR_DEADLINE", "ACT_DEADLINE", "fog-a",
                        500, 256, 900, 1_024, 1_500, false, 3.0 * arrivalScale),
                new TaskProfile("data", "task_data", "SENSOR_DATA", "ACT_DATA", "fog-b",
                        600, 512, 600, 200_000, 7_000, true, 9.0 * arrivalScale));
    }
}
