package com.agent.acornatlas.support.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientBuilderCustomizer;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Demo scene 1 against the real model ({@code ./mvnw -q verify -Pollama}). Loose checks
 * only: the right tool for the right order, and a clean reply. Never exact wording.
 */
@Tag("ollama")
@SpringBootTest(properties = { "spring.datasource.url=jdbc:h2:mem:scene1;DB_CLOSE_DELAY=-1",
        "logging.level.org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor=debug" })
class HazelScene1IT {

    /**
     * Diagnostic: logs every model call (order 0 runs inside the tool-calling loop, which sits
     * at HIGHEST_PRECEDENCE + 300): finish reason, tokens, content and thinking sizes.
     */
    @TestConfiguration
    static class ModelCallLogging {

        @Bean
        ChatClientBuilderCustomizer modelCallLogger() {
            return builder -> builder.defaultAdvisors(SimpleLoggerAdvisor.builder()
                .requestToString(request -> "[scene1] model call, " + request.prompt().getInstructions().size()
                        + " messages")
                .responseToString(HazelScene1IT::describe)
                .order(0)
                .build());
        }

    }

    static String describe(ChatResponse response) {
        if (response == null || response.getResult() == null) {
            return "[scene1] no result";
        }
        Generation result = response.getResult();
        String content = result.getOutput().getText();
        String thinking = result.getMetadata().get("thinking");
        var usage = response.getMetadata().getUsage();
        return "[scene1] finish=" + result.getMetadata().getFinishReason() + " ("
                + result.getMetadata().getFinishReasonCategory() + "), prompt=" + usage.getPromptTokens()
                + ", completion=" + usage.getCompletionTokens() + ", toolCalls=" + result.getOutput().getToolCalls()
                + "\n[scene1] content (" + (content == null ? "null" : content.length()) + "): " + content
                + "\n[scene1] thinking (" + (thinking == null ? "null" : thinking.length()) + "): " + thinking;
    }

    @Autowired
    SupportDesk supportDesk;

    @Test
    void hazelTracksTheDelayedOrder() {
        long start = System.nanoTime();
        ChatTurn turn = supportDesk.handle("scene1-" + UUID.randomUUID(), "maya", """
                Where is my order? It's been a week. Oh, and I'll want to return Clouds for Curious Kids, \
                it was a duplicate gift.""");
        long seconds = (System.nanoTime() - start) / 1_000_000_000;

        System.out.println("[scene1] " + seconds + " s, tool calls:");
        turn.toolCalls().forEach(call -> System.out.println("[scene1]   " + call.name() + " " + call.arguments()));
        System.out.println("[scene1] reply: " + turn.reply());

        assertThat(turn.reply()).isNotBlank().isNotEqualTo(SupportDesk.TROUBLE_REPLY).doesNotContain("</think>");
        assertThat(turn.toolCalls()).as("trackShipment called for AA-1042")
            .anySatisfy(call -> {
                assertThat(call.name()).isEqualTo("trackShipment");
                assertThat(call.arguments()).containsIgnoringCase("AA-1042");
            });
    }

}
