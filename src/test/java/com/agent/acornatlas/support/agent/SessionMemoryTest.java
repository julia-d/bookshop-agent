package com.agent.acornatlas.support.agent;

import static org.assertj.core.api.Assertions.assertThat;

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

import com.agent.acornatlas.support.session.SessionMemoryInspector;
import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

/**
 * Hazel's memory of a chat (SPEC 6.4) through whole runs: the session feature on the
 * top-level agent with the default settings, compaction once 8 turns are reached keeping
 * the last 4, and recall of compacted messages with {@code conversation_search}.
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
    void hazelSeesThePreviousTurnButNotItsToolExchanges() {
        chatModel.replyWithToolCall("findOrders", "{}").reply("You have two orders, AA-1042 and AA-1043.");
        supportDesk.handle("mem-continuity", "maya", "What did I order?");

        chatModel.reply("AA-1042 is the delayed one.");
        supportDesk.handle("mem-continuity", "maya", "Which one is late?");

        List<Message> secondTurnPrompt = chatModel.lastPrompt().getInstructions();
        assertThat(texts(secondTurnPrompt)).containsExactly("What did I order?",
                "You have two orders, AA-1042 and AA-1043.", "Which one is late?");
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
        assertThat(texts(sessionService.getActiveMessages(session))).containsExactly("Message 5", "Reply 5",
                "Message 6", "Reply 6", "Message 7", "Reply 7", "Message 8", "Reply 8");
        // The full log is kept for recall: 16 messages plus the compaction event
        assertThat(inspector.stats(session).eventCount()).isEqualTo(17);
    }

    @Test
    void conversationSearchRecallsAMessageCompactedAway() {
        String session = "mem-recall";
        chatModel.reply("Of course. Returns are free within 30 days if the book is unused.");
        supportDesk.handle(session, "maya", RETURN_MENTION);
        for (int turn = 2; turn <= 8; turn++) {
            talk(session, turn);
        }
        assertThat(texts(sessionService.getActiveMessages(session))).doesNotContain(RETURN_MENTION);

        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("conversation_search", "{\"keywords\":\"return, duplicate\"}")
            .reply("You mentioned returning Clouds for Curious Kids, a duplicate gift.");
        ChatTurn turn = supportDesk.handle(session, "maya", "What about the return I mentioned earlier?");

        assertThat(texts(chatModel.getPrompts().get(promptsBefore).getInstructions())).doesNotContain(RETURN_MENTION);
        assertThat(turn.toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.name()).isEqualTo("conversation_search");
            assertThat(call.result()).contains("Clouds for Curious Kids");
        });
    }

    private void talk(String session, int turn) {
        chatModel.reply("Reply " + turn);
        supportDesk.handle(session, "maya", "Message " + turn);
    }

    /** The conversation's texts, without Hazel's system prompt (sent with each call, never stored). */
    private static List<String> texts(List<Message> messages) {
        return messages.stream().filter(message -> !(message instanceof SystemMessage)).map(Message::getText).toList();
    }

}
