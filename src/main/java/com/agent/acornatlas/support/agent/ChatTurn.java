package com.agent.acornatlas.support.agent;

import java.util.List;

/**
 * The outcome of one customer message: Hazel's reply and the tool calls she made.
 */
public record ChatTurn(String reply, List<ToolCallRecord> toolCalls) {
}
