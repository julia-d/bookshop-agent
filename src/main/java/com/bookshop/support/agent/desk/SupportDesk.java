package com.bookshop.support.agent.desk;

import static com.bookshop.support.agent.desk.SupportDeskUtil.TROUBLE_REPLY;
import static com.bookshop.support.agent.desk.SupportDeskUtil.WAITING_REPLY;
import static com.bookshop.support.agent.desk.SupportDeskUtil.describe;
import static com.bookshop.support.agent.desk.SupportDeskUtil.metadata;
import static com.bookshop.support.agent.desk.SupportDeskUtil.requireText;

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
import org.springframework.stereotype.Service;

import com.bookshop.support.agent.exception.AwaitingApprovalException;
import com.bookshop.support.agent.exception.SessionBusyException;
import com.bookshop.support.agent.exception.SessionCustomerMismatchException;
import com.bookshop.support.agent.graph.step.ApprovalPending;
import com.bookshop.support.agent.recording.ToolCallRecord;
import com.bookshop.support.agent.recording.ToolCallRecorder;
import com.bookshop.support.agent.recording.TriageRecorder;
import com.bookshop.support.approval.ApprovalRepository;
import com.bookshop.support.approval.StaffDecision;
import com.bookshop.support.approval.entity.ApprovalRequest;
import com.bookshop.support.escalation.EscalationRepository;
import com.bookshop.support.escalation.TriageResult;
import com.bookshop.support.session.ChatSessionRepository;
import com.bookshop.support.transcript.Author;
import com.bookshop.support.transcript.TranscriptRepository;

/**
 * Every entry point into a run of the support agent: a customer message ({@link #handle}) and
 * the staff decision resuming a paused run ({@link #decide}). Writes the transcript.
 */
@Slf4j
@Service
public class SupportDesk {

    private final Agent<String, String> supportAgent;

    private final ChatSessionRepository sessions;

    private final ToolCallRecorder toolCalls;

    private final TranscriptRepository transcript;

    private final SessionRunGuard guard;

    private final ApprovalRepository approvals;

    private final TriageRecorder triageResults;

    private final EscalationRepository escalations;

    /**
     * Chats whose run is resuming after the staff decision.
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
     * @throws AwaitingApprovalException        if the session waits for the staff decision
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
        transcript.append(sessionId, Author.SUPPORT_ASSISTANT, reply, metadata(calls, triage, null));
        return new ChatTurn(reply, calls, false, triage, isEscalated(sessionId));
    }

    /**
     * The run created an approval request and waits for staff: show the fixed line.
     */
    private ChatTurn paused(String sessionId, RunIdentification runId, InteractionRequiredException ex) {
        long approvalId = ((ApprovalPending) ex.getPayload()).approvalId();
        // The request step stored the run id on the row, so the staff decision resumes the right
        // run
        String storedRunId = approvals.findById(approvalId).map(ApprovalRequest::runId).orElse(null);
        if (!ex.getRunId().runId().equals(storedRunId)) {
            throw new IllegalStateException("Approval " + approvalId + " is for run " + storedRunId
                    + ", but run " + ex.getRunId().runId() + " paused on it");
        }
        List<ToolCallRecord> calls = toolCalls.drain(runId.runId());
        TriageResult triage = triageResults.drain(runId.runId());
        transcript.append(sessionId, Author.SUPPORT_ASSISTANT, WAITING_REPLY, metadata(calls, triage, approvalId));
        return new ChatTurn(WAITING_REPLY, calls, true, triage, isEscalated(sessionId));
    }

    /**
     * Whether the chat has an escalation ticket. Independent of {@link #isAwaitingApproval}.
     */
    public boolean isEscalated(String sessionId) {
        return escalations.findBySession(sessionId).isPresent();
    }

    /**
     * Whether the chat waits for staff: a PENDING request, or the staff decision still resuming the
     * run (the follow-up isn't written yet, so the chat stays locked).
     */
    public boolean isAwaitingApproval(String sessionId) {
        return resuming.contains(sessionId) || approvals.findPendingForSession(sessionId).isPresent();
    }

    /**
     * The staff decision: resumes the paused run, which carries out an approved action and has the
     * support assistant write the follow-up. Idempotent: only the call that moves the request out
     * of PENDING resumes the run; any other call returns the request as it is and changes nothing.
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
        transcript.append(sessionId, Author.SUPPORT_ASSISTANT, reply,
                Map.of("toolCalls", toolCalls.drain(runId.runId()), "approvalId", request.id()));
    }

    private String failed(String sessionId, RunIdentification runId, RuntimeException ex) {
        log.warn("Run {} of session {} failed", runId.runId(), sessionId, ex);
        transcript.append(sessionId, Author.SYSTEM,
                "The support assistant's run failed: " + describe(ex) + " (run " + runId.runId()
                        + "; details in the server log)",
                Map.of("runId", runId.runId()));
        // A request the failed run created but never paused on would lock the chat for good
        approvals.findByRunId(runId.runId())
                .filter(request -> request.status() == ApprovalRequest.Status.PENDING && !resuming.contains(sessionId))
                .ifPresent(request -> approvals.decide(request.id(), false,
                        "Closed by the system: the support assistant's run failed."));
        return TROUBLE_REPLY;
    }

}
