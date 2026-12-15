package com.bookshop.support.staff.dto;

import java.math.BigDecimal;
import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.bookshop.support.approval.ApprovalAction;
import com.bookshop.support.approval.entity.ApprovalRequest;

/**
 * What the staff page shows: days since delivery let staff apply the 30-day rule (SPEC 4.2).
 */
public record ApprovalViewDto(long id, String sessionId, String customerId, String customerName, ApprovalAction action,
        String summary, @Nullable BigDecimal amount, @Nullable String orderStatus,
        @Nullable Long daysSinceDelivery, ApprovalRequest.Status status, @Nullable String staffNote,
        Instant createdAt, @Nullable Instant decidedAt) {
}
