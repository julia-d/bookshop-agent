package com.agent.acornatlas.support.approval;

import org.jspecify.annotations.Nullable;

/**
 * The outcome of checking a proposed action: the resolved action, or why it was refused.
 */
public record Validation(@Nullable ApprovalAction action, @Nullable String rejection) {

    static Validation valid(ApprovalAction action) {
        return new Validation(action, null);
    }

    static Validation rejected(String rejection) {
        return new Validation(null, rejection);
    }

    /** Not named {@code isValid}: checkpoints serialize this record with Jackson. */
    public boolean passed() {
        return action != null;
    }

}
