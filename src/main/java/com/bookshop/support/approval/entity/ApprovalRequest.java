package com.bookshop.support.approval.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.bookshop.support.approval.ApprovalAction;

/**
 * A proposed action waiting for, or decided by, staff (SPEC 6.7 {@code approval_request}).
 */
public record ApprovalRequest(long id, String sessionId, String customerId, String runId, ApprovalAction action,
        Status status, @Nullable String staffNote, Instant createdAt, @Nullable Instant decidedAt) {

    public enum Status {

        PENDING, APPROVED, DECLINED

    }

}
