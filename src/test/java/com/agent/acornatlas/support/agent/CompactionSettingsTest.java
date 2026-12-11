package com.agent.acornatlas.support.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static com.agent.acornatlas.support.testing.HazelScript.says;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import com.agent.acornatlas.support.agent.desk.SupportDesk;
import com.agent.acornatlas.support.session.SessionMemoryInspector;
import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

/**
 * Compaction follows {@code acorn.session.*}, not the defaults (SPEC 6.4, 7).
 */
@OfflineSpringBootTest
@TestPropertySource(properties = { "acorn.session.compaction-turns=3", "acorn.session.keep-last-turns=1" })
@DirtiesContext
class CompactionSettingsTest {

    @Autowired
    SupportDesk supportDesk;

    @Autowired
    ScriptedChatModel chatModel;

    @Autowired
    SessionService sessionService;

    @Autowired
    SessionMemoryInspector inspector;

    @Test
    void compactionUsesTheConfiguredTurns() {
        talk(1);
        talk(2);
        assertThat(inspector.stats("settings").compactions()).isEmpty();

        talk(3);

        assertThat(inspector.stats("settings").compactions()).hasSize(1);
        assertThat(sessionService.getActiveMessages("settings")).extracting(Message::getText)
            .isEqualTo(List.of("Message 3", says("Reply 3")));
    }

    private void talk(int turn) {
        chatModel.reply(says("Reply " + turn));
        supportDesk.handle("settings", "maya", "Message " + turn);
    }

}
