package com.agent.acornatlas.support.agent;

import static com.agent.acornatlas.support.testing.HazelScript.proposesRefund;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.FileCheckpointStore;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.session.SessionService;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.agent.acornatlas.support.Application;
import com.agent.acornatlas.support.agent.desk.ChatTurn;
import com.agent.acornatlas.support.agent.desk.SupportDesk;
import com.agent.acornatlas.support.agent.desk.SupportDeskUtil;
import com.agent.acornatlas.support.agent.exception.AwaitingApprovalException;
import com.agent.acornatlas.support.approval.ApprovalRepository;
import com.agent.acornatlas.support.approval.RefundRepository;
import com.agent.acornatlas.support.approval.entity.ApprovalRequest;
import com.agent.acornatlas.support.transcript.TranscriptRepository;
import com.agent.acornatlas.support.transcript.entity.TranscriptEntry;

/**
 * Scene R (SPEC 5): the app stops while a run waits for Sam, starts again, and his approval
 * finishes the run exactly once. Two application contexts one after the other, on the same H2
 * file and the real {@link FileCheckpointStore}, both in a temp directory.
 */
class ApprovalRestartTest {

    private static final String PROPOSAL = proposesRefund("I've passed it to Sam.", "AA-1043", "Tiny Engineers",
            "DAMAGED");

    @TempDir
    Path data;

    @Test
    void anApprovalAfterARestartFinishesThePausedRunOnce() {
        long approvalId;
        String runId;
        try (ConfigurableApplicationContext first = start()) {
            first.getBean(ScriptedChatModel.class)
                .replyWithToolCall("findOrders", "{}")
                .reply(PROPOSAL);
            ChatTurn turn = first.getBean(SupportDesk.class)
                .handle("restart-maya", "maya", "My copy of Tiny Engineers arrived with a torn cover.");
            assertThat(turn.awaitingApproval()).isTrue();
            ApprovalRequest pending = first.getBean(ApprovalRepository.class)
                .findPendingForSession("restart-maya")
                .orElseThrow();
            approvalId = pending.id();
            runId = pending.runId();
        }

        try (ConfigurableApplicationContext second = start()) {
            // The chat is still locked after the restart
            SupportDesk desk = second.getBean(SupportDesk.class);
            assertThat(desk.isAwaitingApproval("restart-maya")).isTrue();
            assertThatExceptionOfType(AwaitingApprovalException.class)
                .isThrownBy(() -> desk.handle("restart-maya", "maya", "Any news?"));
            ScriptedChatModel model = second.getBean(ScriptedChatModel.class)
                .reply("Good news: Sam approved your refund.");

            ApprovalRequest decided = second.getBean(SupportDesk.class).decide(approvalId, true, null).orElseThrow();

            assertThat(decided.status()).isEqualTo(ApprovalRequest.Status.APPROVED);
            assertThat(second.getBean(RefundRepository.class).findByApproval(approvalId)).hasSize(1);
            // Only the follow-up was asked for: Hazel's proposal came from the checkpoint
            assertThat(model.getPrompts()).hasSize(1);
            List<TranscriptEntry> entries = second.getBean(TranscriptRepository.class).list("restart-maya");
            assertThat(entries).extracting(TranscriptEntry::text)
                .containsExactly("My copy of Tiny Engineers arrived with a torn cover.", SupportDeskUtil.WAITING_REPLY,
                        "Sam approved request #" + approvalId + ".", "Good news: Sam approved your refund.");
            assertThat(second.getBean(SessionService.class).getActiveMessages("restart-maya"))
                .extracting(Message::getText)
                .containsExactly("My copy of Tiny Engineers arrived with a torn cover.", PROPOSAL,
                        "Good news: Sam approved your refund.");
            // The run completed: its checkpoints are gone
            assertThat(second.getBean(CheckpointStore.class)
                .getLatestSnapshot(new RunIdentification("restart-maya", runId))).isNull();
        }
    }

    private ConfigurableApplicationContext start() {
        String folder = data.toAbsolutePath().toString().replace('\\', '/');
        // Command-line arguments outrank application-offline.yml (in-memory H2)
        return new SpringApplicationBuilder(Application.class, Models.class).profiles("offline")
            .run("--spring.main.web-application-type=none", "--spring.datasource.url=jdbc:h2:file:" + folder + "/acorn",
                    "--acorn.checkpoints.directory=" + folder + "/checkpoints");
    }

    /** Model doubles only: the checkpoint store is the app's own {@link FileCheckpointStore}. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Models {

        @Bean
        @Primary
        ScriptedChatModel scriptedChatModel() {
            return new ScriptedChatModel();
        }

        @Bean
        @Primary
        DecisionModel mockDecisionModel() {
            return mock(DecisionModel.class);
        }

    }

}
