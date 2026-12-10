package com.agent.acornatlas.support.escalation;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.ChoiceAnswer;
import org.springframework.ai.decision.answer.ScoreAnswer;
import org.springframework.ai.decision.input.DecisionInput;
import org.springframework.ai.decision.question.ChoiceQuestion;
import org.springframework.ai.decision.question.DecisionQuestion;
import org.springframework.ai.decision.question.ScoreQuestion;
import org.springframework.ai.decision.question.YesNoQuestion;
import org.springframework.stereotype.Component;

import com.agent.acornatlas.support.AcornProperties;

/**
 * Triage with one decision-model call over the recent conversation (SPEC 4.3, 6.3).
 * Escalates on anger (the most likely satisfaction level is {@code unhappy}, with at least
 * {@code acorn.triage.anger-threshold}) or an upset repeat complaint (yes with at least
 * {@code acorn.triage.repeat-threshold}, and {@code unhappy} is the most likely level, at any
 * probability). On the real model the repeat question alone said yes at 95% to "Can I pre-order
 * the next Tiny Engineers book?" right after scene 1; those lines read as happy, scene 4 as
 * unhappy.
 */
@Component
public class DecisionTriage implements Triage {

    public static final String SATISFACTION = "satisfaction";

    public static final String REPEATED = "repeated";

    public static final String TOPIC = "topic";

    public static final List<String> LEVELS = List.of("unhappy", "neutral", "happy");

    /**
     * What each satisfaction level means. With bare labels the decision model read "Where is my
     * order? It's been a week." as unhappy (0.87), so the opening scene escalated.
     */
    public static final Map<String, String> LEVEL_DESCRIPTIONS = Map.of(
            "unhappy", "angry, upset or fed up: complains strongly, uses capitals or exclamation marks, "
                    + "or says they're losing patience",
            "neutral", "calm or mildly impatient: asks a question or for an update, even about a late or "
                    + "wrong order",
            "happy", "pleased, relieved or thankful");

    public static final Map<String, DecisionQuestion> QUESTIONS = Map.of(
            SATISFACTION, satisfactionQuestion(),
            REPEATED, YesNoQuestion.of("Does the customer say this problem happened before or that they already "
                    + "contacted us about it?"),
            TOPIC, ChoiceQuestion.of("What is the customer's latest message about?", "delivery", "damaged", "return",
                    "order_change", "other"));

    private static final Logger log = LoggerFactory.getLogger(DecisionTriage.class);

    private final DecisionModel decisionModel;

    private final AcornProperties.Triage thresholds;

    public DecisionTriage(DecisionModel decisionModel, AcornProperties properties) {
        this.decisionModel = decisionModel;
        this.thresholds = properties.triage();
    }

    @Override
    public TriageResult assess(List<Message> recent) {
        DecisionResponse response;
        try {
            response = decisionModel.call(DecisionInput.conversation(recent), QUESTIONS);
        }
        catch (RuntimeException ex) {
            log.warn("Triage failed, carrying on without it", ex);
            return TriageResult.noSignal("triage unavailable");
        }
        if (response == null) {
            return TriageResult.noSignal("triage unavailable");
        }

        String satisfaction = null;
        Double unhappy = null;
        if (answered(response, SATISFACTION)) {
            ScoreAnswer score = response.getScore(SATISFACTION);
            satisfaction = LEVELS.get(score.getNearestLevel());
            unhappy = score.getProbabilities().isEmpty() ? null : score.getProbabilities().get(0);
        }
        boolean upset = "unhappy".equals(satisfaction);
        boolean angry = upset && unhappy != null && unhappy >= thresholds.angerThreshold();

        Double repeated = answered(response, REPEATED) ? response.getYesNo(REPEATED).getProbability() : null;
        boolean repeat = upset && repeated != null && repeated >= thresholds.repeatThreshold();

        String topic = null;
        Double topicProbability = null;
        if (answered(response, TOPIC)) {
            ChoiceAnswer choice = response.getChoice(TOPIC);
            topic = choice.getValue();
            topicProbability = choice.getProbability();
        }
        return new TriageResult(satisfaction, unhappy, repeated, topic, topicProbability, angry || repeat,
                reason(angry, repeat));
    }

    private static ScoreQuestion satisfactionQuestion() {
        ScoreQuestion.Builder question = ScoreQuestion.builder()
            .text("How does the customer feel in their latest message?");
        LEVELS.forEach(level -> question.level(level, LEVEL_DESCRIPTIONS.get(level)));
        return question.build();
    }

    private static boolean answered(DecisionResponse response, String question) {
        return response.hasAnswer(question) && !response.isRefused(question);
    }

    private static String reason(boolean angry, boolean repeat) {
        if (angry && repeat) {
            return "angry, and a repeat complaint";
        }
        return angry ? "angry" : repeat ? "a repeat complaint" : "no escalation";
    }

}
