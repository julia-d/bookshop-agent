package com.bookshop.support.agent;

import static com.bookshop.support.testing.SupportAssistantScript.proposesAddress;
import static com.bookshop.support.testing.SupportAssistantScript.proposesCancel;
import static com.bookshop.support.testing.SupportAssistantScript.proposesRefund;
import static com.bookshop.support.testing.SupportAssistantScript.says;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

import com.bookshop.support.agent.desk.ChatTurn;
import com.bookshop.support.agent.desk.SupportDesk;
import com.bookshop.support.agent.desk.SupportDeskUtil;
import com.bookshop.support.agent.exception.AwaitingApprovalException;
import com.bookshop.support.agent.recording.ToolCallRecord;
import com.bookshop.support.approval.ApprovalRepository;
import com.bookshop.support.approval.RefundRepository;
import com.bookshop.support.approval.entity.ApprovalRequest;
import com.bookshop.support.shop.OrderRepository;
import com.bookshop.support.testing.OfflineSpringBootTest;
import com.bookshop.support.transcript.Author;
import com.bookshop.support.transcript.TranscriptRepository;
import com.bookshop.support.transcript.entity.TranscriptEntry;

/**
 * The support assistant proposes, the app validates, the run pauses for staff, the staff decision
 * resumes it (SPEC 4.2, 6.1). Scripted chat model, in-memory checkpoints.
 */
@OfflineSpringBootTest
@DirtiesContext
class ApprovalFlowTest {

    private static final String TORN_COVER = "My copy of Tiny Engineers arrived with a torn cover.";

    @Autowired
    SupportDesk supportDesk;

    @Autowired
    ScriptedChatModel chatModel;

    @Autowired
    ApprovalRepository approvals;

    @Autowired
    RefundRepository refunds;

    @Autowired
    OrderRepository orders;

    @Autowired
    TranscriptRepository transcript;

    @Autowired
    SessionService sessionService;

    @Autowired
    JdbcClient jdbc;

    /** Most tests refund the one copy of Tiny Engineers on AA-1043, so each starts without requests. */
    @BeforeEach
    void noApprovalsYet() {
        jdbc.sql("DELETE FROM refund").update();
        jdbc.sql("DELETE FROM approval_request").update();
    }

    @Test
    void anApprovedRefundRefundsOneCopyAndTheSupportAssistantConfirmsIt() {
        ChatTurn turn = askForRefund("flow-approve");

        assertThat(turn.awaitingApproval()).isTrue();
        assertThat(turn.reply()).isEqualTo(SupportDeskUtil.WAITING_REPLY);
        assertThat(turn.toolCalls()).extracting(ToolCallRecord::name).containsExactly("findOrders");
        ApprovalRequest pending = approvals.findPendingForSession("flow-approve").orElseThrow();
        assertThat(pending.action().describe())
            .isEqualTo("refund of one copy of Tiny Engineers: Bridges & Towers (15.99) from order AA-1043, reason DAMAGED");
        // Nothing of the paused run is in the support assistant's memory yet
        assertThat(sessionService.getActiveMessages("flow-approve")).isEmpty();

        chatModel.reply("Good news: Sam approved your refund for Tiny Engineers.");
        ApprovalRequest decided = supportDesk.decide(pending.id(), true, "So sorry about the cover!").orElseThrow();

        assertThat(decided.status()).isEqualTo(ApprovalRequest.Status.APPROVED);
        assertThat(decided.staffNote()).isEqualTo("So sorry about the cover!");
        assertThat(refunds.findByApproval(pending.id())).singleElement().satisfies(refund -> {
            assertThat(refund.orderId()).isEqualTo("AA-1043");
            assertThat(refund.bookId()).isEqualTo("tiny-engineers");
            assertThat(refund.amount()).isEqualByComparingTo(new BigDecimal("15.99"));
        });
        // The support assistant wrote the follow-up from a private note about the outcome
        assertThat(lastUserText()).contains("Sam approved the refund of one copy of Tiny Engineers",
                "So sorry about the cover!");
        assertThat(lastTranscript("flow-approve").author()).isEqualTo(Author.SUPPORT_ASSISTANT);
        assertThat(lastTranscript("flow-approve").text())
            .isEqualTo("Good news: Sam approved your refund for Tiny Engineers.");
        // Session memory: the whole turn once, without the note
        assertThat(texts(sessionService.getActiveMessages("flow-approve"))).containsExactly(TORN_COVER,
                refundProposal(), "Good news: Sam approved your refund for Tiny Engineers.");
        assertThat(approvals.findPendingForSession("flow-approve")).isEmpty();
    }

    @Test
    void approvingTwiceStillRefundsOnce() {
        askForRefund("flow-twice");
        long id = approvals.findPendingForSession("flow-twice").orElseThrow().id();
        chatModel.reply("Sam approved your refund.");
        supportDesk.decide(id, true, null);
        int prompts = chatModel.getPrompts().size();

        ApprovalRequest again = supportDesk.decide(id, true, "approve again").orElseThrow();
        ApprovalRequest flipped = supportDesk.decide(id, false, "decline instead").orElseThrow();

        assertThat(again.status()).isEqualTo(ApprovalRequest.Status.APPROVED);
        assertThat(flipped.status()).isEqualTo(ApprovalRequest.Status.APPROVED);
        assertThat(flipped.staffNote()).isNull();
        assertThat(refunds.findByApproval(id)).hasSize(1);
        assertThat(chatModel.getPrompts()).hasSize(prompts);
    }

    @Test
    void aDeclinedRefundChangesNothingAndTheSupportAssistantUsesTheStaffNote() {
        askForRefund("flow-decline");
        long id = approvals.findPendingForSession("flow-decline").orElseThrow().id();

        chatModel.reply("Sam couldn't approve it yet: could you send a photo of the cover?");
        ApprovalRequest decided = supportDesk.decide(id, false, "Please send a photo of the damage.").orElseThrow();

        assertThat(decided.status()).isEqualTo(ApprovalRequest.Status.DECLINED);
        assertThat(refunds.findByApproval(id)).isEmpty();
        assertThat(lastUserText()).contains("Sam declined", "Nothing was changed", "Please send a photo of the damage.",
                "offer no vouchers");
        assertThat(lastTranscript("flow-decline").text())
            .isEqualTo("Sam couldn't approve it yet: could you send a photo of the cover?");
        assertThat(texts(sessionService.getActiveMessages("flow-decline")))
            .endsWith("Sam couldn't approve it yet: could you send a photo of the cover?");
    }

    @Test
    void anApprovedAddressChangeUpdatesDanielsOrder() {
        chatModel.replyWithToolCall("findOrders", "{}")
            .reply(proposesAddress("I've asked Sam to update it.", "AA-1044",
                    "Hillside Primary School, 5 Orchard Road, Marlow Green"));
        assertThat(supportDesk.handle("flow-address", "daniel", "Please send our order to 5 Orchard Road instead.")
            .awaitingApproval()).isTrue();
        long id = approvals.findPendingForSession("flow-address").orElseThrow().id();

        chatModel.reply("Done: your books will go to 5 Orchard Road.");
        supportDesk.decide(id, true, null);

        assertThat(orders.findDetail("AA-1044").orElseThrow().address())
            .isEqualTo("Hillside Primary School, 5 Orchard Road, Marlow Green");
        assertThat(orders.findDetail("AA-1044").orElseThrow().status()).isEqualTo("PROCESSING");
        assertThat(lastUserText()).contains("It is done.");
    }

    @Test
    void anInvalidProposalNeverReachesStaffAndTheSupportAssistantExplainsWhy() {
        chatModel.replyWithToolCall("findOrders", "{}")
            .reply(proposesCancel("I'll ask Sam to cancel it.", "AA-1045"))
            .reply("I'm sorry, your order has already shipped, so it can't be cancelled.");

        ChatTurn turn = supportDesk.handle("flow-invalid", "priya", "Please cancel my order.");

        assertThat(turn.awaitingApproval()).isFalse();
        assertThat(turn.reply()).isEqualTo("I'm sorry, your order has already shipped, so it can't be cancelled.");
        assertThat(lastUserText()).contains("could not be passed to Sam",
                "Order AA-1045 is shipped, so it can no longer be changed.");
        assertThat(approvals.findByStatus(null)).noneMatch(request -> request.sessionId().equals("flow-invalid"));
        assertThat(texts(sessionService.getActiveMessages("flow-invalid")))
            .endsWith("I'm sorry, your order has already shipped, so it can't be cancelled.")
            .noneMatch(text -> text.contains("Shop system note"));
    }

    @Test
    void aMessageWhileWaitingForStaffIsRefused() {
        askForRefund("flow-locked");

        assertThatExceptionOfType(AwaitingApprovalException.class)
            .isThrownBy(() -> supportDesk.handle("flow-locked", "maya", "Any news?"));
    }

    @Test
    void theSameRefundCannotBeRequestedTwice() {
        askForRefund("flow-repeat");
        long id = approvals.findPendingForSession("flow-repeat").orElseThrow().id();
        chatModel.reply("Sam approved your refund.");
        supportDesk.decide(id, true, null);

        // AA-1043 has one copy of Tiny Engineers, and it is refunded already
        chatModel.replyWithToolCall("findOrders", "{}")
            .reply(refundProposal())
            .reply("That book has already been refunded.");
        ChatTurn turn = supportDesk.handle("flow-repeat", "maya", "Can I get a refund for Tiny Engineers?");

        assertThat(turn.awaitingApproval()).isFalse();
        assertThat(lastUserText()).contains("already been requested or issued for every copy ordered");
        assertThat(refunds.findByApproval(id)).hasSize(1);
        assertThat(approvals.findByStatus(null)).hasSize(1);
    }

    @Test
    void anEmptyActionIsAnOrdinaryAnswer() {
        chatModel.reply("{\"reply\":\"We ship within two days.\",\"action\":{}}");

        ChatTurn turn = supportDesk.handle("flow-empty", "maya", "How fast do you ship?");

        assertThat(turn.awaitingApproval()).isFalse();
        assertThat(turn.reply()).isEqualTo("We ship within two days.");
        assertThat(approvals.findPendingForSession("flow-empty")).isEmpty();
    }

    @Test
    void theChatStaysLockedUntilTheFollowUpIsWritten() {
        askForRefund("flow-resuming");
        long id = approvals.findPendingForSession("flow-resuming").orElseThrow().id();
        AtomicBoolean lockedDuringFollowUp = new AtomicBoolean();
        chatModel.replyWhen("Shop system note", () -> {
            lockedDuringFollowUp.set(supportDesk.isAwaitingApproval("flow-resuming"));
            return new AssistantMessage("Sam approved your refund.");
        });

        supportDesk.decide(id, true, null);

        assertThat(lockedDuringFollowUp).isTrue();
        assertThat(supportDesk.isAwaitingApproval("flow-resuming")).isFalse();
    }

    @Test
    void aFollowUpInTheSupportAssistantJsonShapeIsShownAsPlainText() {
        askForRefund("flow-json");
        long id = approvals.findPendingForSession("flow-json").orElseThrow().id();

        chatModel.reply(says("Sam approved your refund."));
        supportDesk.decide(id, true, null);

        assertThat(lastTranscript("flow-json").text()).isEqualTo("Sam approved your refund.");
        assertThat(texts(sessionService.getActiveMessages("flow-json"))).endsWith("Sam approved your refund.");
    }

    @Test
    void aFailedFollowUpShowsTheTroubleLineAndKeepsTheDecision() {
        askForRefund("flow-fail");
        long id = approvals.findPendingForSession("flow-fail").orElseThrow().id();

        chatModel.failure("model timed out");
        ApprovalRequest decided = supportDesk.decide(id, true, null).orElseThrow();

        // Known gap (NOTES.md): the refund is issued, but the customer only sees the trouble line
        assertThat(decided.status()).isEqualTo(ApprovalRequest.Status.APPROVED);
        assertThat(refunds.findByApproval(id)).hasSize(1);
        assertThat(lastTranscript("flow-fail").text()).isEqualTo(SupportDeskUtil.TROUBLE_REPLY);
        assertThat(supportDesk.isAwaitingApproval("flow-fail")).isFalse();
    }

    @Test
    void decidingAnUnknownRequestFindsNothing() {
        assertThat(supportDesk.decide(999_999, true, null)).isEmpty();
    }

    private ChatTurn askForRefund(String session) {
        chatModel.replyWithToolCall("findOrders", "{}").reply(refundProposal());
        return supportDesk.handle(session, "maya", TORN_COVER);
    }

    private static String refundProposal() {
        return proposesRefund("I'm so sorry! I've passed a refund request to Sam.", "AA-1043", "Tiny Engineers",
                "DAMAGED");
    }

    private String lastUserText() {
        List<Message> instructions = chatModel.lastPrompt().getInstructions();
        return instructions.get(instructions.size() - 1).getText();
    }

    private TranscriptEntry lastTranscript(String session) {
        List<TranscriptEntry> entries = transcript.list(session);
        return entries.get(entries.size() - 1);
    }

    private static List<String> texts(List<Message> messages) {
        return messages.stream().map(Message::getText).toList();
    }

}
