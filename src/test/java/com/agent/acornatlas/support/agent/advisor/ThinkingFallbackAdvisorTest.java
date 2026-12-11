package com.agent.acornatlas.support.agent.advisor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.ThinkOption;
import org.springframework.ai.tool.ToolCallback;

/**
 * Which model responses get a retry, and what the retry changes.
 */
class ThinkingFallbackAdvisorTest {

    @Test
    void aNormalAnswerNeedsNoRetry() {
        assertThat(ThinkingFallbackAdvisor.problem(response("Your order is on its way.", "stop"))).isNull();
    }

    @Test
    void aToolCallNeedsNoRetryEvenWithoutText() {
        AssistantMessage toolCall = AssistantMessage.builder()
            .content("")
            .properties(Map.of())
            .toolCalls(List.of(new ToolCall("call-1", "function", "findOrders", "{}")))
            .build();
        ChatResponse response = new ChatResponse(List.of(new Generation(toolCall)));

        assertThat(ThinkingFallbackAdvisor.problem(response)).isNull();
    }

    @Test
    void anAnswerCutOffByTheOutputLimitIsRetried() {
        assertThat(ThinkingFallbackAdvisor.problem(response("{\"reply\": \"Your ord", "length")))
            .isEqualTo("hit the output limit");
    }

    @Test
    void anEmptyAnswerIsRetried() {
        assertThat(ThinkingFallbackAdvisor.problem(response("  ", "stop"))).isEqualTo("gave an empty answer");
    }

    @Test
    void noResponseAtAllIsRetried() {
        assertThat(ThinkingFallbackAdvisor.problem(null)).isEqualTo("returned nothing");
        assertThat(ThinkingFallbackAdvisor.problem(new ChatResponse(List.of()))).isEqualTo("returned nothing");
    }

    @Test
    void theRetryOnlyTurnsThinkingOff() {
        OllamaChatOptions options = OllamaChatOptions.builder()
            .model("qwen3:1.7b")
            .temperature(0.2)
            .numCtx(8192)
            .numPredict(1200)
            .enableThinking()
            .toolCallbacks(mock(ToolCallback.class))
            .toolContext("executionContext", "run-1")
            .format("json")
            .build();
        Prompt prompt = new Prompt(List.of(new UserMessage("Where is my order?")), options);

        Prompt retry = ThinkingFallbackAdvisor.withoutThinking(prompt);

        assertThat(retry.getInstructions()).isEqualTo(prompt.getInstructions());
        assertThat(retry.getOptions()).isInstanceOfSatisfying(OllamaChatOptions.class, changed -> {
            assertThat(changed.getThinkOption()).isEqualTo(ThinkOption.ThinkBoolean.DISABLED);
            assertThat(changed.getModel()).isEqualTo("qwen3:1.7b");
            assertThat(changed.getTemperature()).isEqualTo(0.2);
            assertThat(changed.getNumCtx()).isEqualTo(8192);
            assertThat(changed.getNumPredict()).isEqualTo(1200);
            assertThat(changed.getToolCallbacks()).as("the tools stay").hasSize(1);
            assertThat(changed.getToolContext()).as("tools find the customer through it")
                .containsEntry("executionContext", "run-1");
            assertThat(changed.getFormat()).isEqualTo("json");
        });
    }

    @Test
    void otherOptionsAreLeftAlone() {
        Prompt prompt = new Prompt(List.of(new UserMessage("Hi")), ChatOptions.builder().temperature(0.2).build());

        assertThat(ThinkingFallbackAdvisor.withoutThinking(prompt)).isSameAs(prompt);
    }

    @Test
    void aRetryIsSafeOnceTheToolsHaveAnswered() {
        ToolResponseMessage toolResult = ToolResponseMessage.builder()
            .responses(List.of(new ToolResponse("call-1", "findOrders", "[]")))
            .build();
        Prompt afterTools = new Prompt(List.of(new UserMessage("Where is my order?"), toolResult), withTools());

        assertThat(ThinkingFallbackAdvisor.noToolCallDue(afterTools)).isTrue();
    }

    @Test
    void aRetryBeforeTheToolResultsCouldSkipTheLookup() {
        Prompt firstCall = new Prompt(List.of(new UserMessage("Where is my order?")), withTools());

        assertThat(ThinkingFallbackAdvisor.noToolCallDue(firstCall)).isFalse();
    }

    @Test
    void aCallWithoutToolsCanAlwaysBeRetried() {
        Prompt followUp = new Prompt(List.of(new UserMessage("[Shop system note] Refund done.")),
                OllamaChatOptions.builder().model("qwen3:1.7b").build());

        assertThat(ThinkingFallbackAdvisor.noToolCallDue(followUp)).isTrue();
    }

    private static OllamaChatOptions withTools() {
        return OllamaChatOptions.builder().model("qwen3:1.7b").toolCallbacks(mock(ToolCallback.class)).build();
    }

    private static ChatResponse response(String text, String finishReason) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text),
                ChatGenerationMetadata.builder().finishReason(finishReason).build())));
    }

}
