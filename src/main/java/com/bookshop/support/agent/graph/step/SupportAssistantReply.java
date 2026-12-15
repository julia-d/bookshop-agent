package com.bookshop.support.agent.graph.step;

import org.jspecify.annotations.Nullable;

import com.bookshop.support.approval.ProposedAction;

/**
 * The support assistant's structured answer (SPEC 6.2): its reply to the customer and, for a
 * refund or an order change, the action it proposes. Kept tiny for the small local model.
 */
public record SupportAssistantReply(@Nullable String reply, @Nullable ProposedAction action) {
}
