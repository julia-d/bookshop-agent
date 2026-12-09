package com.agent.acornatlas.support.agent;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.stereotype.Service;

import com.agent.acornatlas.support.session.ChatSessionRepository;
import com.agent.acornatlas.support.transcript.Author;
import com.agent.acornatlas.support.transcript.TranscriptRepository;

/**
 * Handles one customer message as one run of the support agent, and writes the transcript.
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

    private final TranscriptRepository transcript;

    private final SessionRunGuard guard;

    public SupportDesk(GraphAgent<String, String> supportAgent, ChatSessionRepository sessions,
            ToolCallRecorder toolCalls, TranscriptRepository transcript, SessionRunGuard guard) {
        this.supportAgent = supportAgent;
        this.sessions = sessions;
        this.toolCalls = toolCalls;
        this.transcript = transcript;
        this.guard = guard;
    }

    /**
     * @throws SessionCustomerMismatchException if the session belongs to another customer
     * @throws SessionBusyException if the session is still answering a previous message
     */
    public ChatTurn handle(String sessionId, String customerId, String text) {
        if (!sessions.bind(sessionId, customerId).equals(customerId)) {
            throw new SessionCustomerMismatchException(sessionId);
        }
        guard.acquire(sessionId);
        try {
            transcript.append(sessionId, Author.CUSTOMER, text, null);
            return run(sessionId, text);
        }
        finally {
            // Phase 3: a run paused for Sam keeps the chat locked until its resume completes.
            guard.release(sessionId);
        }
    }

    private ChatTurn run(String sessionId, String text) {
        RunIdentification runId = RunIdentification.forSession(sessionId);
        String reply;
        try {
            reply = supportAgent.result(text, runId).output();
        }
        catch (InteractionRequiredException ex) {
            // A pause for Sam's approval, not a failure: never hide it behind the "trouble" line.
            // Phase 3 catches it here and saves its run id on the approval row.
            throw ex;
        }
        catch (RuntimeException ex) {
            log.warn("Run {} of session {} failed", runId.runId(), sessionId, ex);
            transcript.append(sessionId, Author.SYSTEM, "Hazel's run failed: " + describe(ex),
                    Map.of("runId", runId.runId()));
            reply = TROUBLE_REPLY;
        }
        List<ToolCallRecord> calls = toolCalls.drain(runId.runId());
        transcript.append(sessionId, Author.HAZEL, reply, Map.of("toolCalls", calls));
        return new ChatTurn(reply, calls);
    }

    /** The error for the SYSTEM row: never null, and short (the full one is in the log). */
    static String describe(Throwable ex) {
        String text = ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
        return text.length() <= 300 ? text : text.substring(0, 300) + "...";
    }

}
