package com.bookshop.support.staff.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.bookshop.support.escalation.TriageResult;
import com.bookshop.support.escalation.entity.EscalationMessage;

/**
 * What the staff page shows for a ticket: the summary, triage scores and the thread.
 */
public record EscalationViewDto(long id, String sessionId, String customerId, String customerName, String priority,
        String status, @Nullable String summary, @Nullable TriageResult triage, List<EscalationMessage> messages,
        Instant createdAt) {
}
