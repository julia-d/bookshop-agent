package com.agent.acornatlas.support.approval;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

import com.agent.acornatlas.support.approval.entity.ApprovalRequest;

/**
 * Approval requests (SPEC 6.7). A PENDING row is also the durable lock of its chat: it
 * survives a restart, unlike the in-memory run guard.
 */
@Repository
public class ApprovalRepository {

    private static final String COLUMNS =
            "id, session_id, customer_id, run_id, action_json, status, staff_note, created_at, decided_at";

    private final JdbcClient jdbc;

    private final JsonMapper json;

    public ApprovalRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Create the PENDING request of a run, or return the one it already created: the step that
     * calls this may run again when the run resumes.
     * @return the request id
     */
    public long createOnce(String sessionId, String customerId, String runId, ApprovalAction action) {
        Optional<ApprovalRequest> existing = findByRunId(runId);
        if (existing.isPresent()) {
            return existing.get().id();
        }
        try {
            jdbc.sql("""
                    INSERT INTO approval_request (session_id, customer_id, run_id, action_json, status, created_at)
                    VALUES (:sessionId, :customerId, :runId, :action, 'PENDING', :now)
                    """)
                .param("sessionId", sessionId)
                .param("customerId", customerId)
                .param("runId", runId)
                .param("action", json.writeValueAsString(action))
                .param("now", Timestamp.from(Instant.now()))
                .update();
        }
        catch (DuplicateKeyException ex) {
            // Created meanwhile for the same run: the unique run_id index keeps it to one
        }
        return findByRunId(runId).orElseThrow().id();
    }

    public Optional<ApprovalRequest> findById(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM approval_request WHERE id = :id")
            .param("id", id)
            .query(this::map)
            .optional();
    }

    public Optional<ApprovalRequest> findByRunId(String runId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM approval_request WHERE run_id = :runId")
            .param("runId", runId)
            .query(this::map)
            .optional();
    }

    public Optional<ApprovalRequest> findPendingForSession(String sessionId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM approval_request WHERE session_id = :sessionId "
                + "AND status = 'PENDING' ORDER BY id")
            .param("sessionId", sessionId)
            .query(this::map)
            .list() // not stream(): an unclosed stream keeps its connection
            .stream()
            .findFirst();
    }

    /** Oldest first; all of them when {@code status} is null. */
    public List<ApprovalRequest> findByStatus(ApprovalRequest.@Nullable Status status) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM approval_request "
                + "WHERE (CAST(:status AS VARCHAR(16)) IS NULL OR status = :status) ORDER BY id")
            .param("status", status == null ? null : status.name())
            .query(this::map)
            .list();
    }

    /**
     * Refund requests for one book of an order that are waiting for Sam or that he approved: each
     * is for one copy. Filtered in Java, since the action is JSON (demo-sized table).
     */
    public long countOpenOrApprovedRefunds(String orderId, String bookId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM approval_request WHERE status IN ('PENDING', 'APPROVED')")
            .query(this::map)
            .list()
            .stream()
            .map(ApprovalRequest::action)
            .filter(action -> action.type() == ApprovalAction.Type.REFUND && orderId.equals(action.orderId())
                    && bookId.equals(action.bookId()))
            .count();
    }

    /**
     * Record Sam's decision, only if the request is still PENDING: the gate that makes deciding
     * idempotent.
     * @return whether this call decided it
     */
    public boolean decide(long id, boolean approved, @Nullable String note) {
        return jdbc.sql("""
                UPDATE approval_request SET status = :status, staff_note = :note, decided_at = :now
                WHERE id = :id AND status = 'PENDING'
                """)
            .param("status", approved ? "APPROVED" : "DECLINED")
            .param("note", note)
            .param("now", Timestamp.from(Instant.now()))
            .param("id", id)
            .update() == 1;
    }

    private ApprovalRequest map(ResultSet rs, int row) throws SQLException {
        Timestamp decidedAt = rs.getTimestamp("decided_at");
        return new ApprovalRequest(rs.getLong("id"), rs.getString("session_id"), rs.getString("customer_id"),
                rs.getString("run_id"), json.readValue(rs.getString("action_json"), ApprovalAction.class),
                ApprovalRequest.Status.valueOf(rs.getString("status")), rs.getString("staff_note"),
                rs.getTimestamp("created_at").toInstant(), decidedAt == null ? null : decidedAt.toInstant());
    }

}
