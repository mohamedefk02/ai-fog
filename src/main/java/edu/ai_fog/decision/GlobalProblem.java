package edu.ai_fog.decision;

import java.util.List;
import java.util.Map;

/** Provider-facing view of a complete static placement problem. */
public record GlobalProblem(List<Task> tasks, List<Node> nodes, List<Option> options) {
    public record Task(String id, int requiredMips, int ramMb, long deadlineMs,
                       boolean sensitive, String sourceNode) { }

    public record Node(String id, double totalMips, long totalRamMb,
                       boolean trusted, boolean available) { }

    public record Option(String id, Map<String, String> assignment,
                         Map<String, Double> estimates) { }
}
