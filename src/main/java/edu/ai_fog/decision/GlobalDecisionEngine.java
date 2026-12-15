package edu.ai_fog.decision;

import java.util.Map;

/** Provider-independent boundary for one global placement decision. */
public interface GlobalDecisionEngine {
    Result choose(GlobalProblem problem);

    record Result(String selectedOption, Map<String, String> assignment,
                  String reason, String model, double responseTimeMs, boolean valid) { }
}
