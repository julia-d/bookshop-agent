package com.agent.acornatlas.support.agent.graph.step;

import org.jspecify.annotations.Nullable;

import com.agent.acornatlas.support.approval.ProposedAction;

/**
 * Hazel's structured answer (SPEC 6.2): her reply to the customer and, for a refund or an order
 * change, the action she proposes. Kept tiny for the small local model.
 */
public record HazelReply(@Nullable String reply, @Nullable ProposedAction action) {
}
