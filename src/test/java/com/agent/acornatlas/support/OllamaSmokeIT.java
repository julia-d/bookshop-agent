package com.agent.acornatlas.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.ChoiceAnswer;
import org.springframework.ai.decision.question.ChoiceQuestion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Smoke test against a real Ollama: one chat call and one decision call. Run with
 * {@code ./mvnw -q verify -Pollama}. Missing models are pulled on start.
 */
@Tag("ollama")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:smoke;DB_CLOSE_DELAY=-1")
class OllamaSmokeIT {

    @Autowired
    ChatModel chatModel;

    @Autowired
    DecisionModel decisionModel;

    @Test
    void chatModelAnswers() {
        String reply = chatModel.call("Reply with the single word: hello");

        System.out.println("[smoke] chat reply: " + reply);
        // Loose check: the answer is there and no reasoning leaked into the reply text.
        assertThat(reply).containsIgnoringCase("hello").doesNotContain("</think>");
        assertThat(reply.length()).as("reply length").isLessThan(100);
    }

    @Test
    void decisionModelAnswersAChoiceQuestion() {
        DecisionResponse response = decisionModel.call(
                "Where is my order? I ordered it a week ago and it still hasn't arrived.",
                Map.of("topic", ChoiceQuestion.of("What is the message about?",
                        "delivery", "damaged", "return", "order_change", "other")));

        assertThat(response.isRefused("topic")).isFalse();
        ChoiceAnswer topic = response.getChoice("topic");
        System.out.println("[smoke] decision topic: " + topic.getValue() + " p=" + topic.getProbability());
        assertThat(topic.getValue()).isIn("delivery", "damaged", "return", "order_change", "other");
        assertThat(topic.getProbability()).isNotNull().isBetween(0.0, 1.0);
    }

}
