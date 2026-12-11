package com.agent.acornatlas.support.agent.graph.step;

import com.agent.acornatlas.support.escalation.TriageResult;

/**
 * The triage step's output: the customer message for Hazel, the triage result, and whether
 * this message opens the session's escalation.
 */
public record TriageStep(String text, TriageResult triage, boolean newEscalation) {
}
