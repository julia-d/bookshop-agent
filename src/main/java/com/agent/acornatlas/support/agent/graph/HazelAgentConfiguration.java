package com.agent.acornatlas.support.agent.graph;

import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

import com.agent.acornatlas.support.agent.advisor.EscalationNoteAdvisor;
import com.agent.acornatlas.support.agent.advisor.ThinkingFallbackAdvisor;
import com.agent.acornatlas.support.agent.advisor.ToolLimitGuardAdvisor;
import com.agent.acornatlas.support.agent.graph.step.HazelReply;
import com.agent.acornatlas.support.agent.tool.HazelTools;
import com.agent.acornatlas.support.escalation.EscalationRepository;

/**
 * Hazel, the subagents the support graph runs: answering the customer, and writing follow-ups.
 */
@Configuration(proxyBeanMethods = false)
class HazelAgentConfiguration {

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
    static ChatClientAgent<String, String> hazelFollowUp(ChatClient.Builder builder, Resource systemPrompt,
            EscalationRepository escalations) {
        return ChatClientAgent.builder(builder.clone()
            .defaultSystem(systemPrompt)
            .defaultAdvisors(new EscalationNoteAdvisor(escalations), new ThinkingFallbackAdvisor())
            .build()).build();
    }

}
