package com.agent.acornatlas.support.escalation;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * An escalation ticket (SPEC 4.3, 6.7): at most one per session.
 * @param summary the 3-bullet summary, {@code null} until it is written
 */
public record Escalation(long id, String sessionId, String customerId, String priority, @Nullable String summary,
        @Nullable TriageResult triage, String status, Instant createdAt) {
}
