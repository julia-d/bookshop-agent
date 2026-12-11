/**
 * The values passed between the support graph's steps: each record is the output of one step
 * and the input of the next, except {@code ApprovalPending}, the payload a run pauses with.
 * Not statuses: where a paused run stopped is kept in its checkpoint, and the status of an
 * approval request in {@code ApprovalRequest.Status}. More step values live with the code that
 * makes them: {@code Validation}, {@code StaffDecision} and {@code ActionOutcome} in the
 * approval package.
 */
package com.agent.acornatlas.support.agent.graph.step;
