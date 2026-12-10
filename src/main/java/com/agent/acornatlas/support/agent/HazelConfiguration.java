package com.agent.acornatlas.support.agent;

import java.io.File;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.FileCheckpointStore;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.session.SessionFeature;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.util.StringUtils;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import com.agent.acornatlas.support.AcornProperties;
import com.agent.acornatlas.support.approval.ActionExecutor;
import com.agent.acornatlas.support.approval.ActionOutcome;
import com.agent.acornatlas.support.approval.ActionValidator;
import com.agent.acornatlas.support.approval.ApprovalRepository;
import com.agent.acornatlas.support.approval.StaffDecision;
import com.agent.acornatlas.support.approval.Validation;
import com.agent.acornatlas.support.escalation.EscalationRepository;
import com.agent.acornatlas.support.session.ChatSessionRepository;

/**
 * Hazel and the agent graph that runs one customer message.
 */
@Configuration(proxyBeanMethods = false)
class HazelConfiguration {

    /**
     * Hazel's client: her system prompt and read-only tools. No memory advisor: the agent run
     * carries the conversation (and never {@code SessionAdvisors}). The autoconfigured builder
     * brings the tool call limits ({@code spring.ai.tools.limits}); the guard turns a broken
     * limit into a failed run. A model call that thinks itself out of an answer is retried once
     * without thinking ({@link ThinkingFallbackAdvisor}).
     */
    @Bean
    ChatClient hazelChatClient(ChatClient.Builder builder, HazelTools tools,
            @Value("classpath:prompts/hazel-system.txt") Resource systemPrompt, EscalationRepository escalations) {
        return builder.clone()
            .defaultSystem(systemPrompt)
            .defaultTools(tools)
            .defaultAdvisors(new ToolLimitGuardAdvisor(), new EscalationNoteAdvisor(escalations),
                    new ThinkingFallbackAdvisor())
            .build();
    }

    /** Hazel answering the customer: her reply plus an optional proposed action. */
    @Bean
    ChatClientAgent<String, HazelReply> hazel(ChatClient hazelChatClient) {
        return ChatClientAgent.builder(hazelChatClient).outputType(HazelReply.class).build();
    }

    /**
     * Hazel writing a follow-up from a shop system note: same voice, no tools, plain text. Not a
     * bean, so it can't be injected where {@link #hazel} is meant.
     */
    private static ChatClientAgent<String, String> hazelFollowUp(ChatClient.Builder builder, Resource systemPrompt,
            EscalationRepository escalations) {
        return ChatClientAgent.builder(builder.clone()
            .defaultSystem(systemPrompt)
            .defaultAdvisors(new EscalationNoteAdvisor(escalations), new ThinkingFallbackAdvisor())
            .build()).build();
    }

    /** Durable checkpoints: a run paused for Sam survives a restart (scene R). */
    @Bean
    CheckpointStore checkpointStore(AcornProperties properties) {
        return new FileCheckpointStore(new File(properties.checkpoints().directory()));
    }

    /**
     * The top-level agent: one run per customer message, one session per chat (SPEC 6.1).
     *
     * <pre>
     * start → triage ─[no new escalation]─────────→ hazel
     *            └─[new escalation]→ escalate ────↗
     *
     * hazel ─[no action]──────────────────────────────────────────────────→ end
     *   └─[action]→ validate ─[rejected]→ explain ────────────────────────┐
     *                  └─[valid]→ requestApproval → awaitSam → execute → followUp ─┴→ remember → end
     * </pre>
     *
     * Triage (decision model) runs on every message; the first escalation opens the session's
     * ticket and writes its summary before Hazel answers (SPEC 4.3, 6.1).
     *
     * Hazel runs DELEGATED: she starts from the session's conversation, and only the customer
     * message and her reply go back to it. The follow-up runs FORKED: Hazel sees the whole chat,
     * but the shop note stays private, and {@code remember} adds only her text. Edge conditions
     * and transformers are pure, since a resumed run follows its edges again; the steps around
     * the pause are idempotent. Session and checkpoint features can only be enabled here.
     */
    @Bean
    GraphAgent<String, String> supportAgent(ChatClientAgent<String, HazelReply> hazel, ChatClient.Builder builder,
            @Value("classpath:prompts/hazel-system.txt") Resource systemPrompt, ToolCallRecorder toolCallRecorder,
            SessionFeature sessionFeature, CheckpointStore checkpointStore, ActionValidator validator,
            ApprovalRepository approvals, ActionExecutor executor, ChatSessionRepository sessions,
            EscalationSteps escalationSteps, EscalationRepository escalations) {
        ChatClientAgent<String, String> followUpAgent = hazelFollowUp(builder, systemPrompt, escalations);

        Node<String, TriageStep> triage = AgentNodes.builder("triage")
            .inputType(String.class)
            .outputType(TriageStep.class)
            .action(escalationSteps::triage)
            .build();
        Node<TriageStep, String> escalate = AgentNodes.builder("escalate")
            .inputType(TriageStep.class)
            .outputType(String.class)
            .action(escalationSteps::escalate)
            .build();
        Node<String, HazelReply> hazelNode = AgentNodes.subAgent("hazel", hazel);
        Node<HazelReply, Validation> validate = AgentNodes.builder("validate")
            .inputType(HazelReply.class)
            .outputType(Validation.class)
            .action((reply, ctx) -> validator.validate(reply.action(), customerOf(ctx, sessions)))
            .build();
        Node<Validation, ApprovalTicket> requestApproval = AgentNodes.builder("requestApproval")
            .inputType(Validation.class)
            .outputType(ApprovalTicket.class)
            .action((validation, ctx) -> new ApprovalTicket(approvals.createOnce(ctx.getRunId().sessionId(),
                    customerOf(ctx, sessions), ctx.getRunId().runId(), validation.action())))
            .build();
        Node<ApprovalTicket, StaffDecision> awaitSam = AgentNodes.interrupt("awaitSam", ApprovalTicket.class,
                StaffDecision.class, ticket -> new ApprovalPending(ticket.approvalId()));
        Node<StaffDecision, ActionOutcome> execute = AgentNodes.builder("execute")
            .inputType(StaffDecision.class)
            .outputType(ActionOutcome.class)
            .action((decision, ctx) -> executor.execute(decision))
            .build();
        Node<String, String> followUp = AgentNodes.subAgent("followUp", followUpAgent,
                ExecutionContextPropagation.FORKED);
        Node<String, String> explain = AgentNodes.subAgent("explain", followUpAgent,
                ExecutionContextPropagation.FORKED);
        Node<String, String> remember = AgentNodes.contributeMessage("remember", String.class, AssistantMessage::new);

        Graph<String, String> graph = Graph.builder()
            .inputType(String.class)
            .outputType(String.class)
            .build(g -> g.edge(g.start, triage)
                .conditionalEdge(triage, escalate, TriageStep::newEscalation)
                .edge(triage, hazelNode, step -> !step.newEscalation(), TriageStep::text)
                .edge(escalate, hazelNode)
                .edge(hazelNode, g.end, reply -> !proposes(reply), HazelReply::reply)
                .conditionalEdge(hazelNode, validate, HazelConfiguration::proposes)
                .edge(validate, explain, validation -> !validation.passed(),
                        validation -> explainNote(validation.rejection()))
                .conditionalEdge(validate, requestApproval, Validation::passed)
                .edge(requestApproval, awaitSam)
                .edge(awaitSam, execute)
                .transformingEdge(execute, followUp, outcome -> followUpNote(outcome.note()))
                .transformingEdge(followUp, remember, HazelConfiguration::plainText)
                .transformingEdge(explain, remember, HazelConfiguration::plainText)
                .edge(remember, g.end));
        return GraphAgent.builder(graph)
            .name("support-desk")
            .interceptor(toolCallRecorder)
            .enable(sessionFeature)
            .enable(new CheckpointFeature(checkpointStore))
            .build();
    }

    private static String customerOf(ExecutionContext ctx, ChatSessionRepository sessions) {
        String sessionId = ctx.getRunId().sessionId();
        return sessions.customerOf(sessionId).orElseThrow(() -> new IllegalStateException("This chat has no customer"));
    }

    /**
     * Whether Hazel proposed an action. A small model often sends an empty {@code "action": {}}
     * for "no action": that is no proposal, not an invalid one.
     */
    static boolean proposes(HazelReply reply) {
        return reply.action() != null && StringUtils.hasText(reply.action().type());
    }

    static String followUpNote(String outcome) {
        return "[Shop system note, not from the customer] " + outcome
                + " Write a short reply to the customer about this. Promise nothing beyond this note and "
                + "offer no vouchers or discounts. " + PLAIN_TEXT;
    }

    static String explainNote(String rejection) {
        return "[Shop system note, not from the customer] The request could not be passed to Sam: " + rejection
                + " Explain this kindly to the customer in a short reply, and don't promise anything. " + PLAIN_TEXT;
    }

    private static final String PLAIN_TEXT = "Answer in plain text only: no JSON, no action, no tools.";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Hazel's follow-up as plain text. Her earlier turns in the chat are JSON, so she may answer
     * in that shape too: keep only the reply. Pure, as an edge transformer must be.
     */
    static String plainText(String text) {
        String trimmed = text.strip();
        if (trimmed.startsWith("{")) {
            try {
                HazelReply reply = JSON.readValue(trimmed, HazelReply.class);
                if (StringUtils.hasText(reply.reply())) {
                    return reply.reply();
                }
            }
            catch (JacksonException ex) {
                // Not her JSON answer after all
            }
        }
        return text;
    }

}
