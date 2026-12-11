package com.agent.acornatlas.support.staff.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.agent.acornatlas.support.escalation.TriageResult;
import com.agent.acornatlas.support.escalation.entity.EscalationMessage;

/**
 * What the staff page shows for a ticket: the summary, triage scores and the thread.
 */
public record EscalationView(long id, String sessionId, String customerId, String customerName, String priority,
        String status, @Nullable String summary, @Nullable TriageResult triage, List<EscalationMessage> messages,
        Instant createdAt) {
}
