package com.agent.acornatlas.support.testing;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.springframework.ai.decision.DecisionPrompt;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.ChoiceAnswer;
import org.springframework.ai.decision.answer.DecisionAnswer;
import org.springframework.ai.decision.answer.RefusalAnswer;
import org.springframework.ai.decision.answer.ScoreAnswer;
import org.springframework.ai.decision.answer.YesNoAnswer;

import com.agent.acornatlas.support.escalation.DecisionTriage;

/**
 * Decision-model answers to the triage questions, for scripting the mocked {@code DecisionModel}.
 */
public final class TriageScript {

    private static final DecisionPrompt PROMPT = DecisionPrompt.builder()
        .text("triage")
        .questions(DecisionTriage.QUESTIONS)
        .build();

    private TriageScript() {
    }

    /** Clearly unhappy, no repeat: escalates on anger. */
    public static DecisionResponse angry() {
        return response(satisfaction(0.85, 0.1, 0.05), repeated(0.1), topic("delivery"));
    }

    /** Neutral and new: no escalation. */
    public static DecisionResponse calm() {
        return response(satisfaction(0.05, 0.8, 0.15), repeated(0.05), topic("other"));
    }

    public static DecisionResponse response(DecisionAnswer satisfaction, DecisionAnswer repeated,
            DecisionAnswer topic) {
        return DecisionResponse.builder(PROMPT)
            .answer(DecisionTriage.SATISFACTION, satisfaction)
            .answer(DecisionTriage.REPEATED, repeated)
            .answer(DecisionTriage.TOPIC, topic)
            .build();
    }

    /** Probabilities of unhappy, neutral, happy. */
    public static ScoreAnswer satisfaction(double... probabilities) {
        List<Double> levels = IntStream.range(0, probabilities.length).mapToObj(i -> probabilities[i]).toList();
        double expected = IntStream.range(0, probabilities.length).mapToDouble(i -> i * probabilities[i]).sum();
        return ScoreAnswer.builder().value(expected).probabilities(levels).build();
    }

    public static YesNoAnswer repeated(double probability) {
        return YesNoAnswer.builder().probability(probability).build();
    }

    public static ChoiceAnswer topic(String topic) {
        return ChoiceAnswer.builder().value(topic).probabilities(Map.of(topic, 0.9)).build();
    }

    public static RefusalAnswer refused() {
        return RefusalAnswer.builder().reason("can't tell").build();
    }

}
