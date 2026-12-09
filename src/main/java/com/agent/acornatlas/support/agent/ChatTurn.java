package com.agent.acornatlas.support.agent;

import java.util.List;

/**
 * The outcome of one customer message: what the customer sees, the tool calls Hazel made, and
 * whether the run now waits for Sam.
 */
public record ChatTurn(String reply, List<ToolCallRecord> toolCalls, boolean awaitingApproval) {
}
