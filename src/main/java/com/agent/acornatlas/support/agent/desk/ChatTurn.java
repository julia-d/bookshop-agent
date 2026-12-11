package com.agent.acornatlas.support.agent.desk;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.agent.acornatlas.support.agent.recording.ToolCallRecord;
import com.agent.acornatlas.support.escalation.TriageResult;

/**
 * The outcome of one customer message: what the customer sees, the tool calls Hazel made,
 * whether the run now waits for Sam, the triage result ({@code null} if the run failed before
 * triage), and whether the chat is escalated.
 */
public record ChatTurn(String reply, List<ToolCallRecord> toolCalls, boolean awaitingApproval,
        @Nullable TriageResult triage, boolean escalated) {
}
