package com.agent.acornatlas.support.escalation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.util.Assert;

import tools.jackson.databind.json.JsonMapper;

import com.agent.acornatlas.support.escalation.entity.Escalation;
import com.agent.acornatlas.support.escalation.entity.EscalationMessage;
import com.agent.acornatlas.support.transcript.Author;

/**
 * Escalation tickets and their threads (SPEC 4.3, 6.7).
 */
@Repository
public class EscalationRepository {

    private static final String COLUMNS =
            "id, session_id, customer_id, priority, summary, triage_json, status, created_at";

    private final JdbcClient jdbc;

    private final JsonMapper json;

    public EscalationRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Open the session's URGENT ticket, or return the one it already has: escalation happens at
     * most once per session (the unique session index makes sure of it).
     * @return the ticket id
     */
    public long createOnce(String sessionId, String customerId, TriageResult triage) {
        Optional<Escalation> existing = findBySession(sessionId);
        if (existing.isPresent()) {
            return existing.get().id();
        }
        try {
            jdbc.sql("""
                    INSERT INTO escalation (session_id, customer_id, priority, triage_json, status, created_at)
                    VALUES (:sessionId, :customerId, 'URGENT', :triage, 'OPEN', :now)
                    """)
                .param("sessionId", sessionId)
                .param("customerId", customerId)
                .param("triage", json.writeValueAsString(triage))
                .param("now", Timestamp.from(Instant.now()))
                .update();
        }
        catch (DuplicateKeyException ex) {
            // Opened meanwhile for the same session: keep that one
        }
        return findBySession(sessionId).orElseThrow().id();
    }

    public void updateSummary(long id, String summary) {
        jdbc.sql("UPDATE escalation SET summary = :summary WHERE id = :id")
            .param("summary", summary)
            .param("id", id)
            .update();
    }

    public Optional<Escalation> findBySession(String sessionId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM escalation WHERE session_id = :sessionId")
            .param("sessionId", sessionId)
            .query(this::map)
            .optional();
    }

    public Optional<Escalation> findById(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM escalation WHERE id = :id").param("id", id).query(this::map).optional();
    }

    /** All tickets, newest first. */
    public List<Escalation> findAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM escalation ORDER BY id DESC").query(this::map).list();
    }

    public void addMessage(long escalationId, Author author, String text) {
        Assert.isTrue(author == Author.CUSTOMER || author == Author.STAFF, "A ticket message is from the customer or Sam");
        jdbc.sql("""
                INSERT INTO escalation_message (escalation_id, author, text, created_at)
                VALUES (:escalationId, :author, :text, :now)
                """)
            .param("escalationId", escalationId)
            .param("author", author.name())
            .param("text", text)
            .param("now", Timestamp.from(Instant.now()))
            .update();
    }

    /** The ticket's thread, oldest first. */
    public List<EscalationMessage> messages(long escalationId) {
        return jdbc.sql("""
                SELECT id, escalation_id, author, text, created_at FROM escalation_message
                WHERE escalation_id = :escalationId ORDER BY id
                """)
            .param("escalationId", escalationId)
            .query((rs, rowNum) -> new EscalationMessage(rs.getLong("id"), rs.getLong("escalation_id"),
                    Author.valueOf(rs.getString("author")), rs.getString("text"),
                    rs.getTimestamp("created_at").toInstant()))
            .list();
    }

    private Escalation map(ResultSet rs, int rowNum) throws SQLException {
        String triage = rs.getString("triage_json");
        return new Escalation(rs.getLong("id"), rs.getString("session_id"), rs.getString("customer_id"),
                rs.getString("priority"), rs.getString("summary"),
                triage == null ? null : json.readValue(triage, TriageResult.class), rs.getString("status"),
                rs.getTimestamp("created_at").toInstant());
    }

}
