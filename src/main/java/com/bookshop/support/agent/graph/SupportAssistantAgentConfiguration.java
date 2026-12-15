package com.bookshop.support.agent.graph;

import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

import com.bookshop.support.agent.advisor.EscalationNoteAdvisor;
import com.bookshop.support.agent.advisor.ThinkingFallbackAdvisor;
import com.bookshop.support.agent.advisor.ToolLimitGuardAdvisor;
import com.bookshop.support.agent.graph.step.SupportAssistantReply;
import com.bookshop.support.agent.tool.SupportAssistantTools;
import com.bookshop.support.escalation.EscalationRepository;

/**
 * The support assistant, the subagents the support graph runs: answering the customer, and writing
 * follow-ups.
 */
@Configuration(proxyBeanMethods = false)
class SupportAssistantAgentConfiguration {

    /**
     * The support assistant's client: its system prompt and read-only tools. No memory advisor: the
     * agent run carries the conversation (and never {@code SessionAdvisors}). The autoconfigured
     * builder brings the tool call limits ({@code spring.ai.tools.limits}); the guard turns a
     * broken limit into a failed run. A model call that thinks itself out of an answer is retried
     * once without thinking ({@link ThinkingFallbackAdvisor}).
     */
    @Bean
    ChatClient supportAssistantChatClient(ChatClient.Builder builder, SupportAssistantTools tools,
            @Value("classpath:prompts/support-assistant-system.txt") Resource systemPrompt,
            EscalationRepository escalations) {
        return builder.clone()
            .defaultSystem(systemPrompt)
            .defaultTools(tools)
            .defaultAdvisors(new ToolLimitGuardAdvisor(), new EscalationNoteAdvisor(escalations),
                    new ThinkingFallbackAdvisor())
            .build();
    }

    /** The support assistant answering the customer: its reply plus an optional proposed action. */
    @Bean
    ChatClientAgent<String, SupportAssistantReply> supportAssistant(ChatClient supportAssistantChatClient) {
        return ChatClientAgent.builder(supportAssistantChatClient).outputType(SupportAssistantReply.class).build();
    }

    /**
     * The support assistant writing a follow-up from a shop system note: same voice, no tools,
     * plain text. Not a bean, so it can't be injected where {@link #supportAssistant} is meant.
     */
    static ChatClientAgent<String, String> supportAssistantFollowUp(ChatClient.Builder builder, Resource systemPrompt,
            EscalationRepository escalations) {
        return ChatClientAgent.builder(builder.clone()
            .defaultSystem(systemPrompt)
            .defaultAdvisors(new EscalationNoteAdvisor(escalations), new ThinkingFallbackAdvisor())
            .build()).build();
    }

}
