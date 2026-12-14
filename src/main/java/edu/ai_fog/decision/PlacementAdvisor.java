package edu.ai_fog.decision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Applies hard constraints before invoking a policy or an AI provider. */
public final class PlacementAdvisor {
    public static final String DEFER = "defer";
    private final DecisionEngine aiEngine;

    public PlacementAdvisor(DecisionEngine aiEngine) {
        this.aiEngine = aiEngine;
    }

    public DecisionEngine.DecisionResult decide(
            String strategy, DecisionEngine.TaskState task,
            List<DecisionEngine.Candidate> allCandidates) {
        List<DecisionEngine.Candidate> feasible = new ArrayList<>();
        for (DecisionEngine.Candidate candidate : allCandidates) {
            if (CandidateEligibility.eligible(task, candidate)) {
                feasible.add(candidate);
            }
        }

        if (feasible.isEmpty()) {
            return new DecisionEngine.DecisionResult(DEFER,
                    "No destination satisfies availability, trust, CPU, RAM and deadline constraints",
                    "constraint-filter", 0, true, false);
        }
        List<String> actions = new ArrayList<>();
        feasible.forEach(c -> actions.add(c.id()));
        actions.add(DEFER);

        if ("cloud".equals(strategy)) {
            boolean cloudFeasible = feasible.stream().anyMatch(c -> "cloud".equals(c.id()));
            return new DecisionEngine.DecisionResult(cloudFeasible ? "cloud" : DEFER,
                    cloudFeasible ? "Cloud-only baseline" : "Cloud is infeasible under shared constraints",
                    "cloud-only", 0, true, false);
        }
        if ("heuristic".equals(strategy)) {
            return heuristic(feasible, "lowest estimated completion time");
        }

        DecisionEngine.DecisionResult response = aiEngine.choose(task, feasible, actions);
        if (response == null || !response.valid() || !actions.contains(response.selectedNode())) {
            String detail = response == null ? "no provider response" : response.reason();
            if (detail == null || detail.isBlank()) detail = "invalid or infeasible choice";
            detail = detail.replaceAll("[\\r\\n]+", " ");
            if (detail.length() > 240) detail = detail.substring(0, 240);
            DecisionEngine.DecisionResult fallback = heuristic(feasible,
                    "AI fallback (" + responseModel(response) + "): " + detail);
            return new DecisionEngine.DecisionResult(fallback.selectedNode(), fallback.reason(),
                    response == null ? "ai-error" : response.model(),
                    response == null ? 0 : response.responseTimeMs(), false, true);
        }
        return response;
    }

    private static String responseModel(DecisionEngine.DecisionResult response) {
        return response == null || response.model() == null || response.model().isBlank()
                ? "unknown provider" : response.model();
    }

    public static DecisionEngine.DecisionResult heuristic(
            List<DecisionEngine.Candidate> candidates, String reason) {
        return candidates.stream().min(Comparator.comparingDouble(
                        DecisionEngine.Candidate::estimatedCompletionMs))
                .<DecisionEngine.DecisionResult>map(c -> new DecisionEngine.DecisionResult(
                        c.id(), reason, "heuristic", 0, true, false))
                .orElseGet(() -> new DecisionEngine.DecisionResult(DEFER, "No feasible candidate",
                        "heuristic", 0, true, false));
    }
}
