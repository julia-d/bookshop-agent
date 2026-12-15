package com.bookshop.support.agent.advisor;

import java.util.List;
import java.util.Optional;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;

import reactor.core.publisher.Flux;

import com.bookshop.support.escalation.EscalationRepository;
import com.bookshop.support.escalation.entity.Escalation;
import com.bookshop.support.escalation.entity.EscalationMessage;
import com.bookshop.support.transcript.Author;

/**
 * Once a chat is escalated, adds the escalation note to the support assistant's system prompt for
 * the rest of the session (SPEC 4.3): the calm tone, the shop manager has the case, and everything
 * staff told the customer. Staff replies come in here, not through session memory: writing to the
 * session outside a run would make a run paused for approval drop the customer's message on resume.
 * The run's {@link ExecutionContext} is in the advisor context ({@code ChatClientAgent} puts it
 * there), so the session id comes from it. Runs before the tool loop, once per support assistant
 * call.
 */
public class EscalationNoteAdvisor implements CallAdvisor, StreamAdvisor {

    static final int ORDER = ToolCallingAdvisor.DEFAULT_ORDER - 200;

    public static final String NOTE = """
            ESCALATION NOTE: this customer is upset or has written about this before. The case is \
            with Sam, the shop manager. Be calm, brief and sincere. Acknowledge the problem, use no \
            book references, and tell the customer that Sam has the case and will get back to them. \
            Never offer vouchers or discounts yourself.""";

    private final EscalationRepository escalations;

    public EscalationNoteAdvisor(EscalationRepository escalations) {
        this.escalations = escalations;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        return chain.nextCall(withNote(request));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return chain.nextStream(withNote(request));
    }

    private ChatClientRequest withNote(ChatClientRequest request) {
        if (!(request.context().get(ExecutionContext.KEY) instanceof ExecutionContext context)) {
            return request;
        }
        Optional<Escalation> escalation = escalations.findBySession(context.getRunId().sessionId());
        if (escalation.isEmpty()) {
            return request;
        }
        String note = note(escalations.messages(escalation.get().id()));
        return request.mutate()
            .prompt(request.prompt()
                .augmentSystemMessage(system -> system.mutate().text(system.getText() + "\n\n" + note).build()))
            .build();
    }

    static String note(List<EscalationMessage> thread) {
        List<String> staffSaid = thread.stream()
            .filter(message -> message.author() == Author.STAFF)
            .map(message -> "- " + message.text())
            .toList();
        if (staffSaid.isEmpty()) {
            return NOTE;
        }
        return NOTE + "\nSam (shop manager) has already written to the customer in this chat, oldest first:\n"
                + String.join("\n", staffSaid)
                + "\nKeep to what Sam said. Don't repeat a voucher code unless the customer asks for it.";
    }

    @Override
    public String getName() {
        return "escalationNote";
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

}
