package com.agent.acornatlas.support.agent.tool;

import java.util.Optional;

/**
 * A tool's answer to a call it can't serve, written for the model: what was wrong and what to
 * do instead, with no internal details. The only tool error text the model and the
 * Behind-the-scenes panel get; any other exception becomes a fixed line (the log has the full
 * one).
 */
public class ToolRefusal extends IllegalArgumentException {

    public ToolRefusal(String message) {
        super(message);
    }

    /** The refusal in the exception's cause chain: tool callbacks wrap what the tool threw. */
    public static Optional<ToolRefusal> in(Throwable ex) {
        Throwable cause = ex;
        for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
            if (cause instanceof ToolRefusal refusal) {
                return Optional.of(refusal);
            }
        }
        return Optional.empty();
    }

}
