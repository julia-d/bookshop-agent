package com.agent.acornatlas.support.agent.graph;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import lombok.extern.slf4j.Slf4j;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.agent.acornatlas.support.agent.advisor.EscalationNoteAdvisor;
import com.agent.acornatlas.support.agent.graph.step.TriageStep;
import com.agent.acornatlas.support.agent.recording.TriageRecorder;
import com.agent.acornatlas.support.escalation.EscalationRepository;
import com.agent.acornatlas.support.escalation.Triage;
import com.agent.acornatlas.support.escalation.TriageResult;
import com.agent.acornatlas.support.escalation.entity.Escalation;
import com.agent.acornatlas.support.session.ChatSessionRepository;
import com.agent.acornatlas.support.shop.CustomerRepository;
import com.agent.acornatlas.support.shop.entity.Customer;
import com.agent.acornatlas.support.transcript.Author;
import com.agent.acornatlas.support.transcript.TranscriptRepository;
import com.agent.acornatlas.support.transcript.entity.TranscriptEntry;

/**
 * The two graph steps before Hazel (SPEC 4.3, 6.1): triage every customer message, and open
 * the session's escalation the first time triage asks for it. Neither sits around the
 * interrupt, so a resumed run never repeats them.
 */
@Slf4j
@Component
class EscalationSteps {

    /** SPEC 6.3: triage looks at the last 6 messages of the conversation. */
    static final int RECENT_MESSAGES = 6;

    static final String SUMMARY_UNAVAILABLE = "(summary unavailable)";

    private final Triage triage;

    private final TriageRecorder recorder;

    private final EscalationRepository escalations;

    private final TranscriptRepository transcript;

    private final ChatSessionRepository sessions;

    private final CustomerRepository customers;

    private final ChatClient summaryClient;

    EscalationSteps(Triage triage, TriageRecorder recorder, EscalationRepository escalations,
            TranscriptRepository transcript, ChatSessionRepository sessions, CustomerRepository customers,
            ChatClient.Builder builder, @Value("classpath:prompts/escalation-summary.txt") Resource summaryPrompt) {
        this.triage = triage;
        this.recorder = recorder;
        this.escalations = escalations;
        this.transcript = transcript;
        this.sessions = sessions;
        this.customers = customers;
        this.summaryClient = summaryClient(builder, summaryPrompt);
    }

    /**
     * The summary's own client: no tools, and thinking off. The summary needs no reasoning, and
     * with thinking on, qwen3:1.7b can think for many minutes and hold up the escalating turn
     * (with it off: a clean answer in about 5 s). ChatClient merges these options onto the
     * model's configured ones, so only the think flag changes.
     */
    static ChatClient summaryClient(ChatClient.Builder builder, Resource summaryPrompt) {
        return builder.clone()
            .defaultSystem(summaryPrompt)
            .defaultOptions(OllamaChatOptions.builder().disableThinking())
            .build();
    }

    /**
     * Triage the customer message (already in the transcript). Once the session has a ticket,
     * every later message joins its thread instead of opening another.
     */
    TriageStep triage(String text, ExecutionContext ctx) {
        String sessionId = ctx.getRunId().sessionId();
        TriageResult result = triage.assess(recentMessages(sessionId));
        recorder.record(ctx.getRunId().runId(), result);
        Optional<Escalation> open = escalations.findBySession(sessionId);
        if (open.isPresent()) {
            escalations.addMessage(open.get().id(), Author.CUSTOMER, text);
            return new TriageStep(text, result, false);
        }
        return new TriageStep(text, result, result.escalate());
    }

    /**
     * Open the URGENT ticket, then write its summary in a separate model call (SPEC 4.3 order).
     * A failed summary never stops the escalation. Hazel's calm-tone note follows from the
     * ticket ({@link EscalationNoteAdvisor}).
     * @return the customer message, for Hazel
     */
    String escalate(TriageStep step, ExecutionContext ctx) {
        String sessionId = ctx.getRunId().sessionId();
        String customerId = sessions.customerOf(sessionId)
            .orElseThrow(() -> new IllegalStateException("This chat has no customer"));
        long id = escalations.createOnce(sessionId, customerId, step.triage());
        // The message that escalated starts the thread, so Sam sees it even without a summary
        escalations.addMessage(id, Author.CUSTOMER, step.text());
        escalations.updateSummary(id, summarize(sessionId, customerId));
        return step.text();
    }

    private String summarize(String sessionId, String customerId) {
        String name = customers.findAll()
            .stream()
            .filter(customer -> customer.id().equals(customerId))
            .map(Customer::name)
            .findFirst()
            .orElse(customerId);
        String conversation = transcript.recent(sessionId, RECENT_MESSAGES)
            .stream()
            .map(entry -> speaker(entry) + ": " + entry.text())
            .collect(Collectors.joining("\n"));
        try {
            String summary = summaryClient.prompt().user("Customer: " + name + "\n\n" + conversation).call().content();
            return StringUtils.hasText(summary) ? summary.strip() : SUMMARY_UNAVAILABLE;
        }
        catch (RuntimeException ex) {
            log.warn("Escalation summary for session {} failed", sessionId, ex);
            return SUMMARY_UNAVAILABLE;
        }
    }

    private List<Message> recentMessages(String sessionId) {
        return transcript.recent(sessionId, RECENT_MESSAGES)
            .stream()
            .<Message>map(entry -> entry.author() == Author.CUSTOMER ? new UserMessage(entry.text())
                    : new AssistantMessage(entry.text()))
            .toList();
    }

    private static String speaker(TranscriptEntry entry) {
        return switch (entry.author()) {
            case CUSTOMER -> "Customer";
            case STAFF -> "Sam (shop manager)";
            default -> "Hazel";
        };
    }

}
