package com.agent.acornatlas.support.approval.entity;

import java.math.BigDecimal;

/**
 * A refund issued for an approved request (SPEC 6.7 {@code refund}).
 */
public record Refund(long approvalId, String orderId, String bookId, String reason, BigDecimal amount,
        String status) {
}
