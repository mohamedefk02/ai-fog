package edu.ai_fog.decision;

/** Kept separate so provider output can never make an ineligible node valid. */
public final class CandidateEligibility {
    private CandidateEligibility() { }

    public static boolean eligible(DecisionEngine.TaskState task,
                                   DecisionEngine.Candidate candidate) {
        return candidate.available()
                && (!task.sensitive() || candidate.trusted())
                && candidate.availableMips() >= task.requiredMips()
                && candidate.availableRamMb() >= task.ramMb()
                && candidate.estimatedCompletionMs() <= task.deadlineMs();
    }
}
