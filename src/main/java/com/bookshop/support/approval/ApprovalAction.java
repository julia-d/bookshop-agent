package com.bookshop.support.approval;

import java.math.BigDecimal;

import org.jspecify.annotations.Nullable;

/**
 * A validated action, resolved against the shop data: what staff approve and the app carries out.
 * Stored as JSON on the approval row.
 */
public record ApprovalAction(Type type, String orderId, @Nullable String bookId, @Nullable String bookTitle,
        @Nullable String reason, @Nullable BigDecimal amount, @Nullable Change change, @Nullable String newAddress) {

    public enum Type {

        REFUND, ORDER_CHANGE

    }

    public enum Change {

        CANCEL, ADDRESS

    }

    static ApprovalAction refund(String orderId, String bookId, String bookTitle, String reason, BigDecimal amount) {
        return new ApprovalAction(Type.REFUND, orderId, bookId, bookTitle, reason, amount, null, null);
    }

    static ApprovalAction orderChange(String orderId, Change change, @Nullable String newAddress) {
        return new ApprovalAction(Type.ORDER_CHANGE, orderId, null, null, null, null, change, newAddress);
    }

    /** One line for staff and for the support assistant's notes. */
    public String describe() {
        return switch (type) {
            case REFUND -> "refund of one copy of " + bookTitle + " (" + amount + ") from order " + orderId
                    + ", reason " + reason;
            case ORDER_CHANGE -> change == Change.CANCEL ? "cancellation of order " + orderId
                    : "new delivery address for order " + orderId + ": " + newAddress;
        };
    }

}
