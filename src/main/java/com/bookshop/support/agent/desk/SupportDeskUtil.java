package com.bookshop.support.agent.desk;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.core.JacksonException;

import com.bookshop.support.agent.advisor.ToolLimitGuardAdvisor;
import com.bookshop.support.agent.recording.ToolCallRecord;
import com.bookshop.support.escalation.TriageResult;

/**
 * The fixed replies and the stateless checks and formatting {@link SupportDesk} uses around a run.
 */
public final class SupportDeskUtil {

    /**
     * SPEC 6.6: what the customer sees when a model call fails.
     */
    public static final String TROUBLE_REPLY =
            "I'm having trouble looking that up right now. Please try again in a moment.";

    /**
     * What the customer sees while the run waits for staff (SPEC 5, scene 2).
     */
    public static final String WAITING_REPLY =
            "Thank you. I've passed your request to Sam, our shop manager, who will review it shortly.";

    private SupportDeskUtil() {
    }

    /**
     * An empty answer is a failed run, not a blank chat bubble.
     * @throws EmptyAnswerException if the output is {@code null} or blank
     */
    static String requireText(@Nullable String output) {
        if (output == null || output.isBlank()) {
            throw new EmptyAnswerException();
        }
        return output;
    }

    /**
     * What the behind-the-scenes panel needs on a SUPPORT_ASSISTANT row.
     */
    static Map<String, Object> metadata(List<ToolCallRecord> calls, @Nullable TriageResult triage,
            @Nullable Long approvalId) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("toolCalls", calls);
        if (triage != null) {
            metadata.put("triage", triage);
        }
        if (approvalId != null) {
            metadata.put("approvalId", approvalId);
        }
        return metadata;
    }

    /**
     * The reason for the SYSTEM row, which the customer page's Behind-the-scenes panel shows: a
     * fixed text per kind of failure, never the exception's own message (it can hold internal
     * URLs or SQL). The log has the full exception. Exceptions arrive wrapped by the agent run,
     * so the cause chain is searched.
     */
    static String describe(Throwable ex) {
        Throwable cause = ex;
        for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
            if (cause instanceof ToolLimitGuardAdvisor.ToolCallLimitReachedException) {
                return "the support assistant reached the tool call limit";
            }
            if (cause instanceof EmptyAnswerException || cause instanceof JacksonException) {
                return "the support assistant's answer was empty or couldn't be read";
            }
            // OllamaApi turns HTTP errors into these (RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER)
            if (cause instanceof NonTransientAiException || cause instanceof TransientAiException
                    || cause instanceof RestClientResponseException) {
                return "the model service returned an error";
            }
            if (cause instanceof ResourceAccessException || cause instanceof SocketTimeoutException
                    || cause instanceof ConnectException) {
                return "the model didn't answer in time or couldn't be reached";
            }
        }
        return "an unexpected error";
    }

}
