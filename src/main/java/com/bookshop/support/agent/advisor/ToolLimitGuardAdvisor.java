package com.bookshop.support.agent.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;

import reactor.core.publisher.Flux;

/**
 * Turns a broken tool call limit into a failed run. With {@code on-limit-exceeded: throw}, {@link
 * ToolCallingAdvisor} ends the tool loop and returns the limit message as the model's reply (finish
 * reason {@value ToolCallLimitExceededException#FINISH_REASON}). Without this guard the customer
 * would read that message as the support assistant's answer, and it would be stored in its
 * conversation. Runs outside the tool loop, so it sees the response the loop ends with.
 */
public class ToolLimitGuardAdvisor implements CallAdvisor, StreamAdvisor {

    static final int ORDER = ToolCallingAdvisor.DEFAULT_ORDER - 100;

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        return check(chain.nextCall(request));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return chain.nextStream(request).map(this::check);
    }

    private ChatClientResponse check(ChatClientResponse response) {
        ChatResponse chatResponse = response.chatResponse();
        if (chatResponse != null && chatResponse.getResults()
            .stream()
            .anyMatch(generation -> ToolCallLimitExceededException.FINISH_REASON
                .equals(generation.getMetadata().getFinishReason()))) {
            throw new ToolCallLimitReachedException(chatResponse.getResult().getOutput().getText());
        }
        return response;
    }

    @Override
    public String getName() {
        return "toolLimitGuard";
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    /**
     * The support assistant asked for more tool calls than SPEC 6.2 allows in one customer message.
     */
    public static class ToolCallLimitReachedException extends RuntimeException {

        public ToolCallLimitReachedException(String message) {
            super(message);
        }

    }

}
