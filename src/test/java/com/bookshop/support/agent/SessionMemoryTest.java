package com.bookshop.support.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static com.bookshop.support.testing.SupportAssistantScript.says;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import com.bookshop.support.agent.desk.ChatTurn;
import com.bookshop.support.agent.desk.SupportDesk;
import com.bookshop.support.session.SessionMemoryInspector;
import com.bookshop.support.testing.OfflineSpringBootTest;

/**
 * The support assistant's memory of a chat (SPEC 6.4) through whole runs: the session feature on
 * the top-level agent with the default settings, compaction once 8 turns are reached keeping the
 * last 4, and recall of compacted messages with {@code conversation_search}.
 */
@OfflineSpringBootTest
@DirtiesContext
class SessionMemoryTest {

    private static final String RETURN_MENTION =
            "Oh, and I'll want to return Clouds for Curious Kids, it was a duplicate gift.";

    @Autowired
    SupportDesk supportDesk;

    @Autowired
    ScriptedChatModel chatModel;

    @Autowired
    SessionService sessionService;

    @Autowired
    SessionMemoryInspector inspector;

    @Test
    void supportAssistantSeesThePreviousTurnButNotItsToolExchanges() {
        chatModel.replyWithToolCall("findOrders", "{}").reply(says("You have two orders, AA-1042 and AA-1043."));
        supportDesk.handle("mem-continuity", "maya", "What did I order?");

        chatModel.reply(says("AA-1042 is the delayed one."));
        supportDesk.handle("mem-continuity", "maya", "Which one is late?");

        List<Message> secondTurnPrompt = chatModel.lastPrompt().getInstructions();
        // The support assistant's earlier reply is stored as it was written: its structured answer.
        // The JSON format instructions go with the current message to the model only, never into
        // the session.
        assertThat(texts(secondTurnPrompt)).hasSize(3)
            .startsWith("What did I order?", says("You have two orders, AA-1042 and AA-1043."));
        assertThat(texts(secondTurnPrompt).get(2)).startsWith("Which one is late?").contains("JSON");
        assertThat(texts(sessionService.getActiveMessages("mem-continuity"))).containsExactly("What did I order?",
                says("You have two orders, AA-1042 and AA-1043."), "Which one is late?",
                says("AA-1042 is the delayed one."));
        assertThat(secondTurnPrompt).noneMatch(ToolResponseMessage.class::isInstance)
            .noneMatch(message -> message instanceof AssistantMessage assistant && assistant.hasToolCalls());
    }

    @Test
    void compactionKeepsTheLastFourTurnsOnceEightAreReached() {
        String session = "mem-compaction";
        for (int turn = 1; turn <= 7; turn++) {
            talk(session, turn);
        }
        assertThat(inspector.stats(session).compactions()).isEmpty();
        assertThat(sessionService.getActiveMessages(session)).hasSize(14);

        talk(session, 8);

        assertThat(inspector.stats(session).compactions()).hasSize(1);
        assertThat(texts(sessionService.getActiveMessages(session))).containsExactly("Message 5", says("Reply 5"),
                "Message 6", says("Reply 6"), "Message 7", says("Reply 7"), "Message 8", says("Reply 8"));
        // The full log is kept for recall: 16 messages plus the compaction event
        assertThat(inspector.stats(session).eventCount()).isEqualTo(17);
    }

    @Test
    void conversationSearchRecallsAMessageCompactedAway() {
        String session = "mem-recall";
        chatModel.reply(says("Of course. Returns are free within 30 days if the book is unused."));
        supportDesk.handle(session, "maya", RETURN_MENTION);
        for (int turn = 2; turn <= 8; turn++) {
            talk(session, turn);
        }
        assertThat(texts(sessionService.getActiveMessages(session))).doesNotContain(RETURN_MENTION);

        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("conversation_search", "{\"keywords\":\"return, duplicate\"}")
            .reply(says("You mentioned returning Clouds for Curious Kids, a duplicate gift."));
        ChatTurn turn = supportDesk.handle(session, "maya", "What about the return I mentioned earlier?");

        assertThat(texts(chatModel.getPrompts().get(promptsBefore).getInstructions())).doesNotContain(RETURN_MENTION);
        assertThat(turn.toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.name()).isEqualTo("conversation_search");
            assertThat(call.result()).contains("Clouds for Curious Kids");
        });
    }

    private void talk(String session, int turn) {
        chatModel.reply(says("Reply " + turn));
        supportDesk.handle(session, "maya", "Message " + turn);
    }

    /**
     * The conversation's texts, without the support assistant's system prompt (sent with each call,
     * never stored).
     */
    private static List<String> texts(List<Message> messages) {
        return messages.stream().filter(message -> !(message instanceof SystemMessage)).map(Message::getText).toList();
    }

}
