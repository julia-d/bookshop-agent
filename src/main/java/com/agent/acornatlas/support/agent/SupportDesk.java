package com.agent.acornatlas.support.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.stereotype.Service;

import com.agent.acornatlas.support.session.ChatSessionRepository;

/**
 * Handles one customer message as one run of the support agent.
 */
@Service
public class SupportDesk {

    /** SPEC 6.6: what the customer sees when a model call fails. */
    public static final String TROUBLE_REPLY =
            "I'm having trouble looking that up right now. Please try again in a moment.";

    private static final Logger log = LoggerFactory.getLogger(SupportDesk.class);

    private final Agent<String, String> supportAgent;

    private final ChatSessionRepository sessions;

    private final ToolCallRecorder toolCalls;

    public SupportDesk(GraphAgent<String, String> supportAgent, ChatSessionRepository sessions,
            ToolCallRecorder toolCalls) {
        this.supportAgent = supportAgent;
        this.sessions = sessions;
        this.toolCalls = toolCalls;
    }

    /**
     * @throws SessionCustomerMismatchException if the session belongs to another customer
     */
    public ChatTurn handle(String sessionId, String customerId, String text) {
        if (!sessions.bind(sessionId, customerId).equals(customerId)) {
            throw new SessionCustomerMismatchException(sessionId);
        }
        RunIdentification runId = RunIdentification.forSession(sessionId);
        try {
            String reply = supportAgent.result(text, runId).output();
            return new ChatTurn(reply, toolCalls.drain(runId.runId()));
        }
        catch (InteractionRequiredException ex) {
            // A pause for Sam's approval, not a failure: never hide it behind the "trouble" line.
            // Phase 3 catches it here and saves its run id on the approval row.
            throw ex;
        }
        catch (RuntimeException ex) {
            log.warn("Run {} of session {} failed", runId.runId(), sessionId, ex);
            return new ChatTurn(TROUBLE_REPLY, toolCalls.drain(runId.runId()));
        }
    }

}
