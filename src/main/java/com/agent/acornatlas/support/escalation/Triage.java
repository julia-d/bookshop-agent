package com.agent.acornatlas.support.escalation;

import java.util.List;

import org.springframework.ai.chat.messages.Message;

/**
 * Triage of the latest customer message (SPEC 6.3). An interface, so a fallback (chat model
 * with structured output) can replace the decision model with the same result shape.
 */
public interface Triage {

    /**
     * @param recent the last messages of the chat, oldest first, ending with the customer's
     * latest message
     * @return never fails: a model that can't answer gives a no-signal result
     */
    TriageResult assess(List<Message> recent);

}
