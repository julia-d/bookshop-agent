package com.agent.acornatlas.support.escalation;

import org.jspecify.annotations.Nullable;

/**
 * What triage made of a customer message (SPEC 6.3). A question the model refused, or the
 * whole decision call failing, leaves its fields empty: no signal, never an escalation.
 * @param satisfaction the most likely level: {@code unhappy}, {@code neutral} or {@code happy}
 * @param unhappyProbability the probability of {@code unhappy}
 * @param repeatedProbability the probability that the customer says this happened before
 * @param topic shown on the staff page only
 */
public record TriageResult(@Nullable String satisfaction, @Nullable Double unhappyProbability,
        @Nullable Double repeatedProbability, @Nullable String topic, @Nullable Double topicProbability,
        boolean escalate, String reason) {

    public static TriageResult noSignal(String reason) {
        return new TriageResult(null, null, null, null, null, false, reason);
    }

}
