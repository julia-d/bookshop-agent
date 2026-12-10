package com.agent.acornatlas.support.escalation;

import static com.agent.acornatlas.support.testing.TriageScript.refused;
import static com.agent.acornatlas.support.testing.TriageScript.repeated;
import static com.agent.acornatlas.support.testing.TriageScript.response;
import static com.agent.acornatlas.support.testing.TriageScript.satisfaction;
import static com.agent.acornatlas.support.testing.TriageScript.topic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.ScoreAnswer;
import org.springframework.ai.decision.input.ConversationInput;
import org.springframework.ai.decision.input.DecisionInput;
import org.springframework.ai.decision.question.ScoreLevel;
import org.springframework.ai.decision.question.ScoreQuestion;

import com.agent.acornatlas.support.AcornProperties;

/**
 * SPEC 4.3 thresholds with a mocked decision model: anger >= 0.6 on the most likely level,
 * repeat >= 0.7, refusal is no signal.
 */
class DecisionTriageTest {

    private static final List<Message> RECENT = List.of(new UserMessage("Where is my order?"),
            new AssistantMessage("It's on its way."), new UserMessage("This is the THIRD time I'm writing!"));

    private final DecisionModel decisionModel = mock(DecisionModel.class);

    private final DecisionTriage triage = triage(0.6, 0.7);

    @Test
    void angerAtTheThresholdEscalates() {
        TriageResult result = assess(response(satisfaction(0.6, 0.3, 0.1), repeated(0.1), topic("delivery")));

        assertThat(result.escalate()).isTrue();
        assertThat(result.reason()).isEqualTo("angry");
        assertThat(result.satisfaction()).isEqualTo("unhappy");
        assertThat(result.unhappyProbability()).isEqualTo(0.6);
        assertThat(result.topic()).isEqualTo("delivery");
    }

    /** The most likely level, not the rounded expected value (0.56 would round to neutral). */
    @Test
    void theMostLikelyLevelCountsNotTheExpectedValue() {
        TriageResult result = assess(response(satisfaction(0.62, 0.20, 0.18), repeated(0.1), topic("delivery")));

        assertThat(result.satisfaction()).isEqualTo("unhappy");
        assertThat(result.escalate()).isTrue();
    }

    @Test
    void angerJustBelowTheThresholdDoesNot() {
        TriageResult result = assess(response(satisfaction(0.59, 0.31, 0.1), repeated(0.1), topic("delivery")));

        assertThat(result.satisfaction()).isEqualTo("unhappy");
        assertThat(result.escalate()).isFalse();
        assertThat(result.reason()).isEqualTo("no escalation");
    }

    @Test
    void unhappyMustBeTheMostLikelyLevel() {
        DecisionTriage lowThreshold = triage(0.4, 0.7);
        when(decisionModel.call(any(DecisionInput.class), anyMap()))
            .thenReturn(response(satisfaction(0.45, 0.55, 0.0), repeated(0.1), topic("delivery")));

        TriageResult result = lowThreshold.assess(RECENT);

        assertThat(result.satisfaction()).isEqualTo("neutral");
        assertThat(result.unhappyProbability()).isEqualTo(0.45);
        assertThat(result.escalate()).isFalse();
    }

    /** Upset but under the anger threshold: the repeat is what escalates. */
    @Test
    void anUpsetRepeatComplaintAtTheThresholdEscalates() {
        TriageResult result = assess(response(satisfaction(0.45, 0.35, 0.2), repeated(0.7), topic("delivery")));

        assertThat(result.escalate()).isTrue();
        assertThat(result.reason()).isEqualTo("a repeat complaint");
        assertThat(result.repeatedProbability()).isEqualTo(0.7);
    }

    @Test
    void aRepeatJustBelowTheThresholdDoesNot() {
        assertThat(assess(response(satisfaction(0.45, 0.35, 0.2), repeated(0.69), topic("delivery"))).escalate())
            .isFalse();
    }

    /**
     * The real model's filler 2 ("Can I pre-order the next Tiny Engineers book?"): repeat 95%,
     * but the customer reads as happy.
     */
    @Test
    void aRepeatFromACalmCustomerDoesNotEscalate() {
        TriageResult happy = assess(response(satisfaction(0.40, 0.05, 0.55), repeated(0.95), topic("return")));
        TriageResult neutral = assess(response(satisfaction(0.1, 0.8, 0.1), repeated(0.95), topic("delivery")));

        assertThat(happy.escalate()).isFalse();
        assertThat(happy.repeatedProbability()).as("still shown to staff").isEqualTo(0.95);
        assertThat(neutral.escalate()).isFalse();
        assertThat(neutral.reason()).isEqualTo("no escalation");
    }

    @Test
    void aRepeatWithoutASatisfactionAnswerDoesNotEscalate() {
        assertThat(assess(response(refused(), repeated(0.95), topic("delivery"))).escalate()).isFalse();
    }

    @Test
    void angryAndRepeatedSaysBoth() {
        assertThat(assess(response(satisfaction(0.9, 0.1, 0.0), repeated(0.95), topic("delivery"))).reason())
            .isEqualTo("angry, and a repeat complaint");
    }

    @Test
    void aRefusedSatisfactionIsNoSignal() {
        TriageResult result = assess(response(refused(), repeated(0.1), topic("delivery")));

        assertThat(result.escalate()).isFalse();
        assertThat(result.satisfaction()).isNull();
        assertThat(result.unhappyProbability()).isNull();
        assertThat(result.topic()).isEqualTo("delivery");
    }

    @Test
    void aRefusedRepeatQuestionIsNoSignal() {
        TriageResult result = assess(response(satisfaction(0.1, 0.8, 0.1), refused(), refused()));

        assertThat(result.escalate()).isFalse();
        assertThat(result.repeatedProbability()).isNull();
        assertThat(result.topic()).isNull();
    }

    @Test
    void refusingEverythingNeverEscalates() {
        assertThat(assess(response(refused(), refused(), refused())).escalate()).isFalse();
    }

    @Test
    void aScoreWithoutProbabilitiesIsNoAngerSignal() {
        ScoreAnswer noProbabilities = ScoreAnswer.builder().value(0.0).build();

        TriageResult result = assess(response(noProbabilities, repeated(0.1), topic("delivery")));

        assertThat(result.satisfaction()).isEqualTo("unhappy");
        assertThat(result.unhappyProbability()).isNull();
        assertThat(result.escalate()).isFalse();
    }

    @Test
    void aFailingDecisionModelIsNoSignal() {
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenThrow(new IllegalStateException("timeout"));

        TriageResult result = triage.assess(RECENT);

        assertThat(result).isEqualTo(TriageResult.noSignal("triage unavailable"));
    }

    @Test
    void oneCallOverTheRecentConversationWithAllThreeQuestions() {
        assess(response(satisfaction(0.1, 0.8, 0.1), repeated(0.1), topic("other")));

        ArgumentCaptor<DecisionInput> input = ArgumentCaptor.forClass(DecisionInput.class);
        verify(decisionModel).call(input.capture(), anyMap());
        assertThat(input.getValue()).isInstanceOfSatisfying(ConversationInput.class,
                conversation -> assertThat(conversation.getMessages()).isEqualTo(RECENT));
        assertThat(DecisionTriage.QUESTIONS).containsOnlyKeys("satisfaction", "repeated", "topic");
    }

    @Test
    void everySatisfactionLevelSaysWhatItMeans() {
        assertThat(DecisionTriage.QUESTIONS.get("satisfaction")).isInstanceOfSatisfying(ScoreQuestion.class,
                question -> {
                    assertThat(question.getLevels()).extracting(ScoreLevel::getLabel)
                        .as("unhappy first: its probability is the anger signal")
                        .containsExactly("unhappy", "neutral", "happy");
                    assertThat(question.getLevels()).allSatisfy(
                            level -> assertThat(level.getDescription()).isNotBlank());
                    assertThat(question.getLevels().get(1).getDescription())
                        .as("asking for an update is not anger").contains("update");
                });
    }

    private TriageResult assess(DecisionResponse response) {
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenReturn(response);
        return triage.assess(RECENT);
    }

    private DecisionTriage triage(double anger, double repeat) {
        return new DecisionTriage(decisionModel, new AcornProperties(new AcornProperties.Session(8, 4),
                new AcornProperties.Triage(anger, repeat), new AcornProperties.Checkpoints("unused")));
    }

}
