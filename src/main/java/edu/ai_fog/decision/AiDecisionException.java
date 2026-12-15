package edu.ai_fog.decision;

/** Thrown when the AI strategy cannot obtain a valid decision. No fallback is used. */
public final class AiDecisionException extends RuntimeException {
    public AiDecisionException(String message) {
        super(message);
    }
}
