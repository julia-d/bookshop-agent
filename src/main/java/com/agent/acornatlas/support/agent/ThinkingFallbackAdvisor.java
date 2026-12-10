package com.agent.acornatlas.support.agent;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.util.StringUtils;

/**
 * Recovers a model call that thought itself out of an answer. qwen3:1.7b with thinking on
 * sometimes reasons until the output cap ({@code spring.ai.ollama.chat.num-predict}) cuts it
 * off, or finishes with an empty answer. Such a call is retried once with thinking off, which
 * answers in seconds.
 * <p>
 * Without thinking the model skips tool calls and answers on no data, so a call is retried only
 * where no tool call is still due: the model already has its tool results (the last message is
 * a tool response), or the call offers no tools (the follow-up). A failed first call, before
 * any order was looked up, is not retried. Thinking stays on for every other call.
 * <p>
 * Runs inside the tool loop ({@code ToolCallingAdvisor} re-runs the advisors after it for each
 * model call), so it sees one model call at a time. If the retry is empty too, the response
 * goes on as it is and the run fails into the fixed "trouble" line (SPEC 6.6).
 */
class ThinkingFallbackAdvisor implements CallAdvisor {

    static final int ORDER = ToolCallingAdvisor.DEFAULT_ORDER + 100;

    private static final Logger log = LoggerFactory.getLogger(ThinkingFallbackAdvisor.class);

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        ChatClientResponse response = chain.copy(this).nextCall(request);
        String problem = problem(response.chatResponse());
        if (problem == null) {
            return response;
        }
        if (!noToolCallDue(request.prompt())) {
            log.warn("Model call {} before its tool results: not retried without thinking", problem);
            return response;
        }
        log.warn("Model call {}: retrying once with thinking off", problem);
        ChatClientResponse retry = chain.copy(this)
            .nextCall(request.mutate().prompt(withoutThinking(request.prompt())).build());
        if (problem(retry.chatResponse()) != null) {
            log.warn("The retry without thinking gave no answer either");
        }
        return retry;
    }

    /** Why this response is no usable answer, or {@code null} when it's an answer or a tool call. */
    static @Nullable String problem(@Nullable ChatResponse response) {
        if (response == null || response.getResult() == null) {
            return "returned nothing";
        }
        if (response.hasToolCalls()) {
            return null;
        }
        if (response.hasFinishReasonCategory(FinishReasonCategory.TRUNCATED)) {
            return "hit the output limit";
        }
        return StringUtils.hasText(response.getResult().getOutput().getText()) ? null : "gave an empty answer";
    }

    /** Whether a retry without thinking can't skip a tool call: tools answered, or none offered. */
    static boolean noToolCallDue(Prompt prompt) {
        List<Message> messages = prompt.getInstructions();
        if (!messages.isEmpty() && messages.getLast() instanceof ToolResponseMessage) {
            return true;
        }
        return !(prompt.getOptions() instanceof ToolCallingChatOptions options)
                || options.getToolCallbacks() == null || options.getToolCallbacks().isEmpty();
    }

    /** The same prompt with thinking off; everything else in the options stays. */
    static Prompt withoutThinking(Prompt prompt) {
        if (!(prompt.getOptions() instanceof OllamaChatOptions options)) {
            return prompt;
        }
        return prompt.mutate().chatOptions(options.mutate().disableThinking().build()).build();
    }

    @Override
    public String getName() {
        return "thinkingFallback";
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

}
