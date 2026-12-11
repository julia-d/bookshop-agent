package com.bookshop.support.agent.graph.step;

import org.jspecify.annotations.Nullable;

import com.bookshop.support.approval.ProposedAction;

/**
 * Hazel's structured answer (SPEC 6.2): her reply to the customer and, for a refund or an order
 * change, the action she proposes. Kept tiny for the small local model.
 */
public record HazelReply(@Nullable String reply, @Nullable ProposedAction action) {
}
