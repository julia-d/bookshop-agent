package com.bookshop.support.agent.graph.step;

/**
 * The payload of the {@code InteractionRequiredException} a run throws when it pauses for staff.
 */
public record ApprovalPending(long approvalId) {
}
