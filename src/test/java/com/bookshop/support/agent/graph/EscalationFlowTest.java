package com.bookshop.support.agent.graph;

import static com.bookshop.support.testing.SupportAssistantScript.proposesRefund;
import static com.bookshop.support.testing.SupportAssistantScript.says;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.input.ConversationInput;
import org.springframework.ai.decision.input.DecisionInput;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import com.bookshop.support.agent.advisor.EscalationNoteAdvisor;
import com.bookshop.support.agent.desk.ChatTurn;
import com.bookshop.support.agent.desk.SupportDesk;
import com.bookshop.support.approval.ApprovalRepository;
import com.bookshop.support.escalation.EscalationRepository;
import com.bookshop.support.escalation.StaffReplies;
import com.bookshop.support.escalation.entity.Escalation;
import com.bookshop.support.escalation.entity.EscalationMessage;
import com.bookshop.support.testing.OfflineSpringBootTest;
import com.bookshop.support.testing.TriageScript;
import com.bookshop.support.transcript.Author;
import com.bookshop.support.transcript.TranscriptRepository;
import com.bookshop.support.transcript.entity.TranscriptEntry;

/**
 * Triage and escalation through the whole agent run (SPEC 4.3, scene 4): once per session, a
 * summary in its own model call, the calm-tone note, and the staff reply in the support assistant's
 * next prompt.
 */
@OfflineSpringBootTest
@DirtiesContext
class EscalationFlowTest {

    private static final String SUMMARY_PROMPT = "You write escalation summaries";

    private static final String SUMMARY = """
            - Customer: Maya Chen, upset.
            - Problem: order AA-1042 is late.
            - Tried: tracking was checked before.""";

    @Autowired
    SupportDesk supportDesk;

    @Autowired
    ScriptedChatModel chatModel;

    @Autowired
    DecisionModel decisionModel;

    @Autowired
    EscalationRepository escalations;

    @Autowired
    StaffReplies staffReplies;

    @Autowired
    TranscriptRepository transcript;

    @Autowired
    ApprovalRepository approvals;

    @Autowired
    SessionService sessionService;

    /** The decision model is shared by the tests: no triage script leaks into the next one. */
    @AfterEach
    void resetDecisionModel() {
        reset(decisionModel);
    }

    @Test
    void anAngryMessageOpensOneUrgentTicketWithASummaryAndTheSupportAssistantTurnsCalm() {
        triageAnswers(TriageScript.angry());
        chatModel.replyWhen(SUMMARY_PROMPT, SUMMARY).reply(says("I'm so sorry. Sam, our shop manager, has your case."));

        ChatTurn turn = supportDesk.handle("esc-angry", "maya", "This is the THIRD time I'm writing about my late order!");

        assertThat(turn.reply()).isEqualTo("I'm so sorry. Sam, our shop manager, has your case.");
        assertThat(turn.escalated()).isTrue();
        assertThat(turn.triage()).isNotNull();
        assertThat(turn.triage().escalate()).isTrue();
        assertThat(turn.triage().reason()).isEqualTo("angry");
        Escalation ticket = escalations.findBySession("esc-angry").orElseThrow();
        assertThat(ticket.priority()).isEqualTo("URGENT");
        assertThat(ticket.status()).isEqualTo("OPEN");
        assertThat(ticket.customerId()).isEqualTo("maya");
        assertThat(ticket.summary()).isEqualTo(SUMMARY);
        assertThat(ticket.triage()).isEqualTo(turn.triage());
        // The summary call saw the conversation; the support assistant's call has the escalation
        // note
        assertThat(promptContaining(SUMMARY_PROMPT).getContents()).contains("Maya Chen", "THIRD time");
        assertThat(systemText(chatModel.lastPrompt())).contains("You are Hazel Finch", EscalationNoteAdvisor.NOTE);
        // The triage result is on the support assistant's transcript row for the behind-the-scenes
        // panel
        assertThat(lastSupportAssistantRow("esc-angry").metadata().get("triage").get("reason").asString())
            .isEqualTo("angry");
    }

    @Test
    void aSessionEscalatesOnlyOnceLaterMessagesJoinTheTicket() {
        triageAnswers(TriageScript.angry());
        chatModel.replyWhen(SUMMARY_PROMPT, SUMMARY).reply(says("Sam has your case."));
        supportDesk.handle("esc-once", "maya", "Where is my order?! Nobody answers!");
        long summaryCalls = summaryCalls();

        chatModel.reply(says("Sam is on it, I promise he'll be in touch."));
        ChatTurn second = supportDesk.handle("esc-once", "maya", "I am STILL waiting and I'm furious!");

        assertThat(second.triage().escalate()).as("triage still flags it").isTrue();
        assertThat(second.escalated()).isTrue();
        assertThat(summaryCalls()).as("no second summary").isEqualTo(summaryCalls);
        assertThat(escalations.findAll()).filteredOn(ticket -> ticket.sessionId().equals("esc-once")).hasSize(1);
        long id = escalations.findBySession("esc-once").orElseThrow().id();
        assertThat(escalations.messages(id)).allSatisfy(message -> assertThat(message.author()).isEqualTo(Author.CUSTOMER))
            .extracting(EscalationMessage::text)
            .containsExactly("Where is my order?! Nobody answers!", "I am STILL waiting and I'm furious!");
    }

    @Test
    void anUpsetRepeatComplaintBelowTheAngerThresholdEscalates() {
        triageAnswers(TriageScript.response(TriageScript.satisfaction(0.45, 0.35, 0.2), TriageScript.repeated(0.9),
                TriageScript.topic("delivery")));
        chatModel.replyWhen(SUMMARY_PROMPT, SUMMARY).reply(says("I've passed this to Sam."));

        ChatTurn turn = supportDesk.handle("esc-repeat", "maya", "I already wrote to you about AA-1042 last week.");

        assertThat(turn.triage().reason()).isEqualTo("a repeat complaint");
        assertThat(turn.escalated()).isTrue();
        assertThat(escalations.findBySession("esc-repeat")).isPresent();
    }

    @Test
    void triageSeesTheLastSixConversationMessagesEndingWithTheNewOne() {
        triageAnswers(TriageScript.calm());
        for (int i = 1; i <= 3; i++) {
            chatModel.reply(says("Answer " + i));
            supportDesk.handle("esc-window", "maya", "Question " + i);
        }
        transcript.append("esc-window", Author.SYSTEM, "A system row triage must not see", null);
        chatModel.reply(says("Answer 4"));

        supportDesk.handle("esc-window", "maya", "Question 4");

        ArgumentCaptor<DecisionInput> input = ArgumentCaptor.forClass(DecisionInput.class);
        verify(decisionModel, times(4)).call(input.capture(), anyMap());
        assertThat(input.getValue()).isInstanceOfSatisfying(ConversationInput.class, conversation -> {
            assertThat(conversation.getMessages()).extracting(Message::getText)
                .containsExactly("Answer 1", "Question 2", "Answer 2", "Question 3", "Answer 3", "Question 4");
            assertThat(conversation.getMessages().getFirst()).isInstanceOf(AssistantMessage.class);
            assertThat(conversation.getMessages().getLast()).isInstanceOf(UserMessage.class);
        });
    }

    /**
     * Why staff replies stay out of session memory: a reply while a run waits for approval must
     * not cost the paused turn its customer message, and the follow-up still knows what staff said.
     */
    @Test
    void staffReplyWhileARefundWaitsAndTheResumedRunKeepsTheTurn() {
        triageAnswers(TriageScript.angry());
        chatModel.replyWhen(SUMMARY_PROMPT, SUMMARY).reply(says("Sam has your case."));
        supportDesk.handle("esc-approval", "maya", "Third time asking about my orders!");
        long ticket = escalations.findBySession("esc-approval").orElseThrow().id();

        triageAnswers(TriageScript.calm());
        chatModel.reply(proposesRefund("I've passed it to Sam.", "AA-1043", "Tiny Engineers", "DAMAGED"));
        ChatTurn paused = supportDesk.handle("esc-approval", "maya", "And Tiny Engineers arrived with a torn cover.");
        assertThat(paused.awaitingApproval()).isTrue();
        long approval = approvals.findPendingForSession("esc-approval").orElseThrow().id();

        staffReplies.reply(ticket, "Sam here: I'm sorting out both orders today.", null);
        chatModel.reply("Sam approved your refund for Tiny Engineers.");
        supportDesk.decide(approval, true, "Sorry!");

        assertThat(systemText(chatModel.lastPrompt())).contains(EscalationNoteAdvisor.NOTE,
                "Sam here: I'm sorting out both orders today.");
        assertThat(sessionService.getActiveMessages("esc-approval")).extracting(Message::getText)
            .contains("And Tiny Engineers arrived with a torn cover.", "Sam approved your refund for Tiny Engineers.");
    }

    @Test
    void aStaffReplyShowsInTheChatAndTheSupportAssistantHasItOnItsNextTurn() {
        triageAnswers(TriageScript.angry());
        chatModel.replyWhen(SUMMARY_PROMPT, SUMMARY).reply(says("Sam has your case."));
        supportDesk.handle("esc-staff", "maya", "Third time asking about AA-1042!");
        long id = escalations.findBySession("esc-staff").orElseThrow().id();

        staffReplies.reply(id, "So sorry, Maya. Your order ships today with express delivery.", "SORRY-10");

        TranscriptEntry staffRow = transcript.list("esc-staff").getLast();
        assertThat(staffRow.author()).isEqualTo(Author.STAFF);
        assertThat(staffRow.text()).isEqualTo("So sorry, Maya. Your order ships today with express delivery.\n"
                + "Voucher code: SORRY-10");
        assertThat(escalations.messages(id)).extracting(EscalationMessage::author)
            .containsExactly(Author.CUSTOMER, Author.STAFF);

        triageAnswers(TriageScript.calm());
        chatModel.reply(says("I'm glad Sam could sort it out."));
        ChatTurn next = supportDesk.handle("esc-staff", "maya", "Thanks, that helps.");

        assertThat(next.triage().escalate()).isFalse();
        assertThat(next.escalated()).as("the chat stays escalated").isTrue();
        assertThat(systemText(chatModel.lastPrompt())).contains(EscalationNoteAdvisor.NOTE,
                "So sorry, Maya. Your order ships today with express delivery.", "SORRY-10");
    }

    @Test
    void aCalmMessageOpensNoTicketAndAddsNoNote() {
        triageAnswers(TriageScript.calm());
        chatModel.reply(says("Gift wrapping is available for every order."));

        ChatTurn turn = supportDesk.handle("esc-calm", "maya", "Do you gift wrap?");

        assertThat(turn.escalated()).isFalse();
        assertThat(turn.triage().escalate()).isFalse();
        assertThat(turn.triage().topic()).isEqualTo("other");
        assertThat(escalations.findBySession("esc-calm")).isEmpty();
        assertThat(systemText(chatModel.lastPrompt())).doesNotContain("ESCALATION NOTE");
    }

    @Test
    void aFailedSummaryStillEscalatesAndTheSupportAssistantStillAnswers() {
        triageAnswers(TriageScript.angry());
        chatModel.replyWhen(SUMMARY_PROMPT, () -> {
            throw new IllegalStateException("model down");
        }).reply(says("I'm sorry. Sam has your case."));

        ChatTurn turn = supportDesk.handle("esc-nosummary", "maya", "Unacceptable, third time now!");

        assertThat(turn.reply()).isEqualTo("I'm sorry. Sam has your case.");
        assertThat(escalations.findBySession("esc-nosummary").orElseThrow().summary())
            .isEqualTo(EscalationSteps.SUMMARY_UNAVAILABLE);
    }

    @Test
    void aFailingDecisionModelNeverBlocksTheSupportAssistant() {
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenThrow(new IllegalStateException("down"));
        chatModel.reply(says("Standard shipping takes 3 to 5 business days."));

        ChatTurn turn = supportDesk.handle("esc-nodecision", "maya", "How long does shipping take?");

        assertThat(turn.reply()).isEqualTo("Standard shipping takes 3 to 5 business days.");
        assertThat(turn.triage().reason()).isEqualTo("triage unavailable");
        assertThat(turn.escalated()).isFalse();
    }

    private void triageAnswers(DecisionResponse response) {
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenReturn(response);
    }

    private long summaryCalls() {
        return chatModel.getPrompts().stream().filter(prompt -> prompt.getContents().contains(SUMMARY_PROMPT)).count();
    }

    private Prompt promptContaining(String text) {
        return chatModel.getPrompts()
            .reversed()
            .stream()
            .filter(prompt -> prompt.getContents().contains(text))
            .findFirst()
            .orElseThrow();
    }

    private static String systemText(Prompt prompt) {
        List<Message> system = prompt.getInstructions().stream().filter(SystemMessage.class::isInstance).toList();
        assertThat(system).hasSize(1);
        return system.getFirst().getText();
    }

    private TranscriptEntry lastSupportAssistantRow(String sessionId) {
        return transcript.list(sessionId).reversed().stream()
            .filter(entry -> entry.author() == Author.SUPPORT_ASSISTANT)
            .findFirst()
            .orElseThrow();
    }

}
