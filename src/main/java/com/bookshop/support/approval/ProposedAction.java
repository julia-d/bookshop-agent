package com.bookshop.support.approval;

import org.jspecify.annotations.Nullable;

/**
 * The action the support assistant proposes in its reply (SPEC 4.2): plain strings, so a small
 * model can fill them in; {@link ActionValidator} normalises and checks them.
 *
 * @param type {@code REFUND} or {@code ORDER_CHANGE}
 * @param orderId like {@code AA-1043}
 * @param bookTitle REFUND: the title to refund one copy of
 * @param reason REFUND: {@code DAMAGED}, {@code NOT_RECEIVED} or {@code WRONG_ITEM}
 * @param change ORDER_CHANGE: {@code CANCEL} or {@code ADDRESS}
 * @param newAddress ORDER_CHANGE ADDRESS: the new delivery address
 */
public record ProposedAction(@Nullable String type, @Nullable String orderId, @Nullable String bookTitle,
        @Nullable String reason, @Nullable String change, @Nullable String newAddress) {
}
