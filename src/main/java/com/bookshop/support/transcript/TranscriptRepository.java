package com.bookshop.support.transcript;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

import com.bookshop.support.transcript.entity.TranscriptEntry;

/**
 * The chat transcript (SPEC 6.7): what the UI shows. The support assistant's own memory is the
 * session log, kept by the {@code SessionFeature}.
 */
@Repository
public class TranscriptRepository {

    private final JdbcClient jdbc;

    private final JsonMapper json;

    public TranscriptRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param metadata written as JSON, or {@code null}
     */
    public void append(String sessionId, Author author, String text, @Nullable Object metadata) {
        jdbc.sql("""
                INSERT INTO transcript (session_id, author, text, metadata_json, created_at)
                VALUES (:sessionId, :author, :text, :metadata, :createdAt)
                """)
            .param("sessionId", sessionId)
            .param("author", author.name())
            .param("text", text)
            .param("metadata", metadata == null ? null : json.writeValueAsString(metadata))
            .param("createdAt", Timestamp.from(Instant.now()))
            .update();
    }

    /**
     * The last {@code limit} conversation entries (customer, support assistant and staff; no system
     * rows), oldest first.
     */
    public List<TranscriptEntry> recent(String sessionId, int limit) {
        List<TranscriptEntry> newestFirst = jdbc.sql("""
                SELECT id, author, text, metadata_json, created_at FROM transcript
                WHERE session_id = :sessionId AND author IN ('CUSTOMER', 'SUPPORT_ASSISTANT', 'STAFF')
                ORDER BY id DESC LIMIT :limit
                """)
            .param("sessionId", sessionId)
            .param("limit", limit)
            .query(this::map)
            .list();
        return newestFirst.reversed();
    }

    /** The session's entries, oldest first. */
    public List<TranscriptEntry> list(String sessionId) {
        return jdbc.sql("""
                SELECT id, author, text, metadata_json, created_at FROM transcript
                WHERE session_id = :sessionId ORDER BY id
                """)
            .param("sessionId", sessionId)
            .query(this::map)
            .list();
    }

    private TranscriptEntry map(ResultSet rs, int rowNum) throws SQLException {
        String metadata = rs.getString("metadata_json");
        return new TranscriptEntry(rs.getLong("id"), Author.valueOf(rs.getString("author")), rs.getString("text"),
                metadata == null ? null : json.readTree(metadata), rs.getTimestamp("created_at").toInstant());
    }

}
