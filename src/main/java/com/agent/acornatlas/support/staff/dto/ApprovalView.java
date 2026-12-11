package com.agent.acornatlas.support.staff.dto;

import java.math.BigDecimal;
import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.agent.acornatlas.support.approval.ApprovalAction;
import com.agent.acornatlas.support.approval.entity.ApprovalRequest;

/**
 * What the staff page shows: days since delivery let Sam apply the 30-day rule (SPEC 4.2).
 */
public record ApprovalView(long id, String sessionId, String customerId, String customerName, ApprovalAction action,
        String summary, @Nullable BigDecimal amount, @Nullable String orderStatus,
        @Nullable Long daysSinceDelivery, ApprovalRequest.Status status, @Nullable String staffNote,
        Instant createdAt, @Nullable Instant decidedAt) {
}
