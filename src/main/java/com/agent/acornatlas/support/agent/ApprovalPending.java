package com.agent.acornatlas.support.agent;

/**
 * The payload of the {@code InteractionRequiredException} a run throws when it pauses for Sam.
 */
public record ApprovalPending(long approvalId) {
}
