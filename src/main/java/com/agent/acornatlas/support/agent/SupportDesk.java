package com.agent.acornatlas.support.agent;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import lombok.extern.slf4j.Slf4j;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.core.JacksonException;

import com.agent.acornatlas.support.approval.ApprovalRepository;
import com.agent.acornatlas.support.approval.StaffDecision;
import com.agent.acornatlas.support.approval.entity.ApprovalRequest;
import com.agent.acornatlas.support.escalation.EscalationRepository;
import com.agent.acornatlas.support.escalation.TriageResult;
import com.agent.acornatlas.support.session.ChatSessionRepository;
import com.agent.acornatlas.support.transcript.Author;
import com.agent.acornatlas.support.transcript.TranscriptRepository;

/**
 * Every entry point into a run of the support agent: a customer message ({@link #handle}) and
 * Sam's decision resuming a paused run ({@link #decide}). Writes the transcript.
 */
@Slf4j
@Service
public class SupportDesk {

    /**
     * SPEC 6.6: what the customer sees when a model call fails.
     */
    public static final String TROUBLE_REPLY =
            "I'm having trouble looking that up right now. Please try again in a moment.";

    /**
     * What the customer sees while the run waits for Sam (SPEC 5, scene 2).
     */
    public static final String WAITING_REPLY =
            "Thank you. I've passed your request to Sam, our shop manager, who will review it shortly.";

    private final Agent<String, String> supportAgent;

    private final ChatSessionRepository sessions;

    private final ToolCallRecorder toolCalls;

    private final TranscriptRepository transcript;

    private final SessionRunGuard guard;

    private final ApprovalRepository approvals;

    private final TriageRecorder triageResults;

    private final EscalationRepository escalations;

    /**
     * Chats whose run is resuming after Sam's decision.
     */
    private final Set<String> resuming = ConcurrentHashMap.newKeySet();

    public SupportDesk(GraphAgent<String, String> supportAgent, ChatSessionRepository sessions,
                       ToolCallRecorder toolCalls, TranscriptRepository transcript, SessionRunGuard guard,
                       ApprovalRepository approvals, TriageRecorder triageResults, EscalationRepository escalations) {
        this.supportAgent = supportAgent;
        this.sessions = sessions;
        this.toolCalls = toolCalls;
        this.transcript = transcript;
        this.guard = guard;
        this.approvals = approvals;
        this.triageResults = triageResults;
        this.escalations = escalations;
    }

    /**
     * @throws SessionCustomerMismatchException if the session belongs to another customer
     * @throws SessionBusyException             if the session is still answering a previous message
     * @throws AwaitingApprovalException        if the session waits for Sam's decision
     */
    public ChatTurn handle(String sessionId, String customerId, String text) {
        if (!sessions.bind(sessionId, customerId).equals(customerId)) {
            throw new SessionCustomerMismatchException(sessionId);
        }
        guard.acquire(sessionId);
        try {
            // Checked under the guard: a decision can't resume the run in between
            if (approvals.findPendingForSession(sessionId).isPresent()) {
                throw new AwaitingApprovalException(sessionId);
            }
            transcript.append(sessionId, Author.CUSTOMER, text, null);
            return run(sessionId, text);
        } finally {
            // A paused run stays locked by its PENDING approval row, which survives a restart
            guard.release(sessionId);
        }
    }

    private ChatTurn run(String sessionId, String text) {
        RunIdentification runId = RunIdentification.forSession(sessionId);
        String reply;
        try {
            reply = requireText(supportAgent.result(text, runId).output());
        } catch (InteractionRequiredException ex) {
            try {
                return paused(sessionId, runId, ex);
            } catch (RuntimeException failure) {
                reply = failed(sessionId, runId, failure);
            }
        } catch (RuntimeException ex) {
            reply = failed(sessionId, runId, ex);
        }
        List<ToolCallRecord> calls = toolCalls.drain(runId.runId());
        TriageResult triage = triageResults.drain(runId.runId());
        transcript.append(sessionId, Author.HAZEL, reply, metadata(calls, triage, null));
        return new ChatTurn(reply, calls, false, triage, isEscalated(sessionId));
    }

    /**
     * The run created an approval request and waits for Sam: show the fixed line.
     */
    private ChatTurn paused(String sessionId, RunIdentification runId, InteractionRequiredException ex) {
        long approvalId = ((ApprovalPending) ex.getPayload()).approvalId();
        // The request step stored the run id on the row, so Sam's decision resumes the right run
        String storedRunId = approvals.findById(approvalId).map(ApprovalRequest::runId).orElse(null);
        if (!ex.getRunId().runId().equals(storedRunId)) {
            throw new IllegalStateException("Approval " + approvalId + " is for run " + storedRunId
                    + ", but run " + ex.getRunId().runId() + " paused on it");
        }
        List<ToolCallRecord> calls = toolCalls.drain(runId.runId());
        TriageResult triage = triageResults.drain(runId.runId());
        transcript.append(sessionId, Author.HAZEL, WAITING_REPLY, metadata(calls, triage, approvalId));
        return new ChatTurn(WAITING_REPLY, calls, true, triage, isEscalated(sessionId));
    }

    /**
     * Whether the chat has an escalation ticket. Independent of {@link #isAwaitingApproval}.
     */
    public boolean isEscalated(String sessionId) {
        return escalations.findBySession(sessionId).isPresent();
    }

    /**
     * What the behind-the-scenes panel needs on a HAZEL row.
     */
    private static Map<String, Object> metadata(List<ToolCallRecord> calls, @Nullable TriageResult triage,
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
     * Whether the chat waits for Sam: a PENDING request, or his decision still resuming the run
     * (the follow-up isn't written yet, so the chat stays locked).
     */
    public boolean isAwaitingApproval(String sessionId) {
        return resuming.contains(sessionId) || approvals.findPendingForSession(sessionId).isPresent();
    }

    /**
     * Sam's decision: resumes the paused run, which carries out an approved action and has Hazel
     * write the follow-up. Idempotent: only the call that moves the request out of PENDING
     * resumes the run; any other call returns the request as it is and changes nothing.
     *
     * @return the request after the decision
     * @throws SessionBusyException if a run on the chat is in progress: try again shortly
     */
    public Optional<ApprovalRequest> decide(long approvalId, boolean approved, @Nullable String note) {
        Optional<ApprovalRequest> found = approvals.findById(approvalId);
        if (found.isEmpty() || found.get().status() != ApprovalRequest.Status.PENDING) {
            return found;
        }
        ApprovalRequest request = found.get();
        guard.acquire(request.sessionId());
        resuming.add(request.sessionId());
        try {
            if (approvals.decide(approvalId, approved, note)) {
                resume(request, new StaffDecision(approvalId, approved, note));
            }
        } finally {
            resuming.remove(request.sessionId());
            guard.release(request.sessionId());
        }
        return approvals.findById(approvalId);
    }

    private void resume(ApprovalRequest request, StaffDecision decision) {
        String sessionId = request.sessionId();
        RunIdentification runId = new RunIdentification(sessionId, request.runId());
        transcript.append(sessionId, Author.SYSTEM,
                "Sam " + (decision.approved() ? "approved" : "declined") + " request #" + request.id() + ".",
                Map.of("approvalId", request.id()));
        String reply;
        try {
            reply = requireText(supportAgent.resumeResult(runId, decision).output());
        } catch (RuntimeException ex) {
            reply = failed(sessionId, runId, ex);
        }
        transcript.append(sessionId, Author.HAZEL, reply,
                Map.of("toolCalls", toolCalls.drain(runId.runId()), "approvalId", request.id()));
    }

    private String failed(String sessionId, RunIdentification runId, RuntimeException ex) {
        log.warn("Run {} of session {} failed", runId.runId(), sessionId, ex);
        transcript.append(sessionId, Author.SYSTEM,
                "Hazel's run failed: " + describe(ex) + " (run " + runId.runId() + "; details in the server log)",
                Map.of("runId", runId.runId()));
        // A request the failed run created but never paused on would lock the chat for good
        approvals.findByRunId(runId.runId())
                .filter(request -> request.status() == ApprovalRequest.Status.PENDING && !resuming.contains(sessionId))
                .ifPresent(request -> approvals.decide(request.id(), false, "Closed by the system: Hazel's run failed."));
        return TROUBLE_REPLY;
    }

    /**
     * An empty answer is a failed run, not a blank chat bubble.
     */
    private static String requireText(@Nullable String output) {
        if (output == null || output.isBlank()) {
            throw new EmptyAnswerException();
        }
        return output;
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
                return "Hazel reached the tool call limit";
            }
            if (cause instanceof EmptyAnswerException || cause instanceof JacksonException) {
                return "Hazel's answer was empty or couldn't be read";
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

    /**
     * The run finished without any text for the customer.
     */
    static class EmptyAnswerException extends IllegalStateException {

        EmptyAnswerException() {
            super("Hazel's answer had no text");
        }

    }

}
