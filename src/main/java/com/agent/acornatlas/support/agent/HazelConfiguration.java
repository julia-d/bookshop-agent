package com.agent.acornatlas.support.agent;

import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.graph.Graph;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

/**
 * Hazel and the agent graph that runs one customer message.
 */
@Configuration(proxyBeanMethods = false)
class HazelConfiguration {

    /**
     * Hazel's client: her system prompt and read-only tools. No memory advisor: the agent run
     * carries the conversation (and never {@code SessionAdvisors}). The autoconfigured builder
     * brings the tool call limits ({@code spring.ai.tools.limits}); the guard turns a broken
     * limit into a failed run.
     */
    @Bean
    ChatClient hazelChatClient(ChatClient.Builder builder, HazelTools tools,
            @Value("classpath:prompts/hazel-system.txt") Resource systemPrompt) {
        return builder.defaultSystem(systemPrompt)
            .defaultTools(tools)
            .defaultAdvisors(new ToolLimitGuardAdvisor())
            .build();
    }

    @Bean
    ChatClientAgent<String, String> hazel(ChatClient hazelChatClient) {
        return ChatClientAgent.of(hazelChatClient);
    }

    /**
     * The top-level agent: one run per customer message. Phase 1 has one step, Hazel, run as
     * a subagent (DELEGATED: only the customer message and her reply go back to the main
     * conversation).
     */
    @Bean
    GraphAgent<String, String> supportAgent(ChatClientAgent<String, String> hazel, ToolCallRecorder toolCallRecorder) {
        Graph<String, String> graph = Graph.sequence(AgentNodes.subAgent("hazel", hazel)).build();
        return GraphAgent.builder(graph).name("support-desk").interceptor(toolCallRecorder).build();
    }

}
