package com.agent.acornatlas.support.approval;

import org.jspecify.annotations.Nullable;

/**
 * Sam's decision on an approval request: the value a paused run resumes with.
 */
public record StaffDecision(long approvalId, boolean approved, @Nullable String note) {
}
