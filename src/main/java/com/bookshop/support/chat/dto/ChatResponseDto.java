package com.bookshop.support.chat.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.bookshop.support.agent.recording.ToolCallRecord;
import com.bookshop.support.escalation.TriageResult;

/**
 * The answer to a customer message: the support assistant's reply and what happened behind the
 * scenes (SPEC 6.8).
 */
public record ChatResponseDto(boolean awaitingApproval, boolean escalated, List<ChatMessageDto> messages,
        @Nullable TriageResult triage, List<ToolCallRecord> toolCalls) {
}
