package edu.ai_fog.decision;

import java.util.ArrayList;
import java.util.List;

/** Dependency-free checks for eligibility, valid choices, defer, and AI error behavior. */
public final class DecisionPolicyTest {
    private static int assertions;

    private DecisionPolicyTest() { }

    public static void main(String[] args) {
        eligibilityRejectsInsufficientResourcesAndMissedDeadlines();
        sensitiveTasksRequireTrust();
        advisorFiltersBeforeCallingTheProvider();
        advisorThrowsOnAnInvalidProviderChoice();
        advisorDefersWhenNoCandidateIsFeasible();
        advisorAcceptsAValidProviderChoice();
        System.out.println("PASS DecisionPolicyTest: " + assertions + " assertions");
    }

    private static void eligibilityRejectsInsufficientResourcesAndMissedDeadlines() {
        DecisionEngine.TaskState task = task(false);
        check(CandidateEligibility.eligible(task, candidate("fog-a", 500, 256, 999, true, true)), "exact resource boundary eligible");
        check(!CandidateEligibility.eligible(task, candidate("fog-a", 499, 256, 100, true, true)), "insufficient CPU rejected");
        check(!CandidateEligibility.eligible(task, candidate("fog-a", 500, 255, 100, true, true)), "insufficient RAM rejected");
        check(!CandidateEligibility.eligible(task, candidate("fog-a", 500, 256, 1_001, true, true)), "deadline miss rejected");
        check(!CandidateEligibility.eligible(task, candidate("fog-a", 500, 256, 100, true, false)), "unavailable node rejected");
    }

    private static void sensitiveTasksRequireTrust() {
        DecisionEngine.TaskState sensitive = task(true);
        check(CandidateEligibility.eligible(sensitive, candidate("fog-a", 500, 256, 100, true, true)), "trusted candidate allowed");
        check(!CandidateEligibility.eligible(sensitive, candidate("fog-b", 500, 256, 100, false, true)), "untrusted candidate rejected for sensitive task");
        check(CandidateEligibility.eligible(task(false), candidate("fog-b", 500, 256, 100, false, true)), "untrusted candidate allowed for nonsensitive task");
    }

    private static void advisorFiltersBeforeCallingTheProvider() {
        FakeEngine engine = new FakeEngine("fog-a");
        PlacementAdvisor advisor = new PlacementAdvisor(engine);
        advisor.decide("ai", task(true), List.of(
                candidate("fog-a", 500, 256, 100, true, true),
                candidate("fog-b", 500, 256, 10, false, true)));
        check(engine.seenCandidates.equals(List.of("fog-a")), "provider sees only eligible candidates");
        check(engine.seenActions.equals(List.of("fog-a", PlacementAdvisor.DEFER)), "provider sees only valid actions plus defer");
        check(Math.abs(engine.lastFailureRisk - 0.12) < 1e-9, "provider receives candidate failure risk metric");
    }

    private static void advisorThrowsOnAnInvalidProviderChoice() {
        PlacementAdvisor advisor = new PlacementAdvisor(new FakeEngine("fog-b"));
        boolean threw = false;
        String message = "";
        try {
            advisor.decide("ai", task(true), List.of(
                    candidate("fog-a", 500, 256, 100, true, true),
                    candidate("fog-b", 500, 256, 10, false, true)));
        } catch (AiDecisionException e) {
            threw = true;
            message = e.getMessage();
        }
        check(threw, "invalid model action aborts the AI run instead of falling back");
        check(message.contains("AI decision unavailable"), "error identifies the AI failure");
        check(message.contains("fog-b"), "error identifies the rejected action");
    }

    private static void advisorDefersWhenNoCandidateIsFeasible() {
        FakeEngine engine = new FakeEngine("fog-a");
        PlacementAdvisor advisor = new PlacementAdvisor(engine);
        DecisionEngine.DecisionResult result = advisor.decide("ai", task(false), List.of(
                candidate("fog-a", 500, 256, 100, true, false)));
        check(result.selectedNode().equals(PlacementAdvisor.DEFER), "no-feasible result defers");
        check(engine.calls == 0, "provider is not called when no destination is feasible");
    }

    private static void advisorAcceptsAValidProviderChoice() {
        PlacementAdvisor advisor = new PlacementAdvisor(new FakeEngine("fog-b"));
        DecisionEngine.DecisionResult result = advisor.decide("ai", task(false), List.of(
                candidate("fog-a", 500, 256, 100, true, true),
                candidate("fog-b", 500, 256, 200, true, true)));
        check(result.selectedNode().equals("fog-b"), "valid AI choice is used");
        check(result.reason().equals("test model"), "valid AI choice reason is preserved");
    }

    private static DecisionEngine.TaskState task(boolean sensitive) {
        return new DecisionEngine.TaskState("task-test", 1_000, 500, 256, 5_000, 1_000,
                sensitive, "fog-a");
    }

    private static DecisionEngine.Candidate candidate(String id, double mips, long ram,
                                                       double completionMs, boolean trusted,
                                                       boolean available) {
        return new DecisionEngine.Candidate(id, mips, ram, completionMs, 10, 10_000,
                trusted, available, 0.12);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class FakeEngine implements DecisionEngine {
        private final String response;
        private final List<String> seenCandidates = new ArrayList<>();
        private List<String> seenActions = List.of();
        private double lastFailureRisk = -1.0;
        private int calls;

        private FakeEngine(String response) { this.response = response; }

        @Override public DecisionResult choose(TaskState task, List<Candidate> candidates,
                                               List<String> validActions) {
            calls++;
            candidates.forEach(c -> {
                seenCandidates.add(c.id());
                lastFailureRisk = c.failureRisk();
            });
            seenActions = List.copyOf(validActions);
            return new DecisionResult(response, "test model", "test-provider", 1, true);
        }
    }
}
