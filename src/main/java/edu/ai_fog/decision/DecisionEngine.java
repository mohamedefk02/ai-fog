package edu.ai_fog.decision;

import java.util.List;

/** Provider-independent boundary between placement and an AI decision service. */
public interface DecisionEngine {
    DecisionResult choose(TaskState task, List<Candidate> candidates, List<String> validActions);

    record TaskState(String id, long cpuLength, double requiredMips, int ramMb,
                     long dataBytes, long deadlineMs, boolean sensitive,
                     String sourceNode) { }

    record Candidate(String id, double availableMips, long availableRamMb,
                     double estimatedCompletionMs, double latencyMs,
                     double bandwidthBytesPerSecond, boolean trusted,
                     boolean available, double failureRisk) {
        public Candidate(String id, double availableMips, long availableRamMb,
                         double estimatedCompletionMs, double latencyMs,
                         double bandwidthBytesPerSecond, boolean trusted,
                         boolean available) {
            this(id, availableMips, availableRamMb, estimatedCompletionMs, latencyMs,
                    bandwidthBytesPerSecond, trusted, available, 0.0);
        }
    }

    record DecisionResult(String selectedNode, String reason, String model,
                          double responseTimeMs, boolean valid) { }
}
