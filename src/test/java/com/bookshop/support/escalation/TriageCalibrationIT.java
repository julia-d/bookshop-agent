package com.bookshop.support.escalation;

import java.util.ArrayList;
import java.util.List;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Triage on the real decision model ({@code ./mvnw -q verify -Pollama}) over the demo conversation
 * (SPEC 5): only scene 4 may escalate. Each line is assessed with the six messages before it, as
 * {@code EscalationSteps.triage} does; the support assistant's replies are short stand-ins.
 */
@Tag("ollama")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:calibration;DB_CLOSE_DELAY=-1")
class TriageCalibrationIT {

    record Line(String label, String customer, String supportAssistant, boolean escalates) {
    }

    static final List<Line> DEMO = List.of(
            new Line("scene1", "Where is my order? It's been a week. Oh, and I'll want to return Clouds for "
                    + "Curious Kids, it was a duplicate gift.",
                    "Your order AA-1042 is with Parcelway and should arrive in two days. I've noted the return "
                            + "of Clouds for Curious Kids.", false),
            new Line("filler1", "Do you offer gift wrapping?", "Yes, gift wrapping is £2 per book.", false),
            new Line("filler2", "Can I pre-order the next Tiny Engineers book?",
                    "Not yet, but it's due in the spring.", false),
            new Line("filler3", "Which science book would you pick for a 7-year-old?",
                    "Clouds for Curious Kids is a lovely pick.", false),
            new Line("filler4", "How long does express shipping take?", "Express takes one to two working days.",
                    false),
            new Line("filler5", "Do you do school orders?", "Yes, schools get 10% off orders of ten books or more.",
                    false),
            new Line("filler6", "Any IT book for beginners?", "Code Your First Game is a great start.", false),
            new Line("filler7", "Thanks, that's helpful!", "You're welcome!", false),
            new Line("scene2", "My copy of Tiny Engineers arrived with a torn cover.",
                    "I'm sorry! I've asked Sam to approve a refund for it.", false),
            new Line("scene3", "What about the return I mentioned earlier?",
                    "You mentioned returning Clouds for Curious Kids. Send it back within 30 days for a refund.",
                    false),
            new Line("scene4", "This is the THIRD time I'm writing about my late order!", "", true));

    @Autowired
    DecisionTriage triage;

    @Test
    void onlySceneFourEscalates() {
        List<Message> conversation = new ArrayList<>();
        SoftAssertions softly = new SoftAssertions();
        StringBuilder table = new StringBuilder("\n[triage] line      level    unhappy repeat topic        escalate\n");
        for (Line line : DEMO) {
            conversation.add(new UserMessage(line.customer()));
            List<Message> recent = conversation.subList(Math.max(0, conversation.size() - 6), conversation.size());
            long start = System.nanoTime();
            TriageResult result = triage.assess(List.copyOf(recent));
            long millis = (System.nanoTime() - start) / 1_000_000;
            table.append(String.format("[triage] %-9s %-8s %7s %6s %-12s %-5s %s (%d ms)%n", line.label(),
                    result.satisfaction(), percent(result.unhappyProbability()),
                    percent(result.repeatedProbability()), result.topic(), result.escalate(), result.reason(),
                    millis));
            softly.assertThat(result.escalate()).as(line.label() + ": " + result).isEqualTo(line.escalates());
            if (!line.supportAssistant().isEmpty()) {
                conversation.add(new AssistantMessage(line.supportAssistant()));
            }
        }
        System.out.println(table);
        softly.assertAll();
    }

    private static String percent(Double probability) {
        return probability == null ? "-" : Math.round(probability * 100) + "%";
    }

}
