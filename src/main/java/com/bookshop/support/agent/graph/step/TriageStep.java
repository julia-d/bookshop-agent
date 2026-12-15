package com.bookshop.support.agent.graph.step;

import com.bookshop.support.escalation.TriageResult;

/**
 * The triage step's output: the customer message for the support assistant, the triage result, and
 * whether this message opens the session's escalation.
 */
public record TriageStep(String text, TriageResult triage, boolean newEscalation) {
}
