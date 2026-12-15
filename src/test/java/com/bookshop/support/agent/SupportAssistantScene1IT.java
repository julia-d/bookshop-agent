package com.bookshop.support.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientBuilderCustomizer;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;

import com.bookshop.support.agent.desk.ChatTurn;
import com.bookshop.support.agent.desk.SupportDesk;
import com.bookshop.support.agent.desk.SupportDeskUtil;

/**
 * Demo scene 1 against the real model ({@code ./mvnw -q verify -Pollama}). Loose checks
 * only: the right tool for the right order, and a clean reply. Never exact wording.
 */
@Tag("ollama")
@SpringBootTest(properties = { "spring.datasource.url=jdbc:h2:mem:scene1;DB_CLOSE_DELAY=-1",
        "logging.level.org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor=debug" })
class SupportAssistantScene1IT {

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
                .responseToString(SupportAssistantScene1IT::describe)
                .order(0)
                .build());
        }

        /**
         * Diagnostic: the raw HTTP exchange with Ollama's {@code /api/chat}. The Ollama client
         * is built from Boot's {@code RestClient.Builder}, so customizers apply. Shows what
         * Ollama really returned when the parsed response has tokens but no text.
         */
        @Bean
        RestClientCustomizer rawOllamaLogger() {
            return builder -> builder.requestInterceptor((request, body, execution) -> {
                if (!request.getURI().getPath().endsWith("/api/chat")) {
                    return execution.execute(request, body);
                }
                String sent = new String(body, StandardCharsets.UTF_8);
                System.out.println("[raw] request " + body.length + " bytes, options: "
                        + between(sent, "\"options\":", "}") + ", think: " + between(sent, "\"think\":", ",")
                        + ", format: " + between(sent, "\"format\":", ",\""));
                ClientHttpResponse response = execution.execute(request, body);
                byte[] received = response.getBody().readAllBytes();
                System.out.println("[raw] response " + response.getStatusCode() + ": "
                        + new String(received, StandardCharsets.UTF_8));
                return new BufferedResponse(response, received);
            });
        }

        private static String between(String text, String start, String end) {
            int from = text.indexOf(start);
            if (from < 0) {
                return "(none)";
            }
            int to = text.indexOf(end, from + start.length());
            return text.substring(from + start.length(), to < 0 ? text.length() : Math.min(to + 1, text.length()));
        }

    }

    /** The response again, with the body already read for the log. */
    record BufferedResponse(ClientHttpResponse delegate, byte[] body) implements ClientHttpResponse {

        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return delegate.getStatusCode();
        }

        @Override
        public String getStatusText() throws IOException {
            return delegate.getStatusText();
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(body);
        }

        @Override
        public void close() {
            delegate.close();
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
    void supportAssistantTracksTheDelayedOrder() {
        long start = System.nanoTime();
        ChatTurn turn = supportDesk.handle("scene1-" + UUID.randomUUID(), "maya", """
                Where is my order? It's been a week. Oh, and I'll want to return Clouds for Curious Kids, \
                it was a duplicate gift.""");
        long seconds = (System.nanoTime() - start) / 1_000_000_000;

        System.out.println("[scene1] " + seconds + " s, tool calls:");
        turn.toolCalls().forEach(call -> System.out.println("[scene1]   " + call.name() + " " + call.arguments()));
        System.out.println("[scene1] reply: " + turn.reply());

        assertThat(turn.reply()).isNotBlank().isNotEqualTo(SupportDeskUtil.TROUBLE_REPLY).doesNotContain("</think>");
        assertThat(turn.toolCalls()).as("trackShipment called for AA-1042")
            .anySatisfy(call -> {
                assertThat(call.name()).isEqualTo("trackShipment");
                assertThat(call.arguments()).containsIgnoringCase("AA-1042");
            });
    }

}
