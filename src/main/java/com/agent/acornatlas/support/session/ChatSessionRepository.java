package com.agent.acornatlas.support.session;

import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Binds a chat session (a browser-generated id) to its customer. Tools look the customer up
 * here from the session id of the run, so the model never supplies a customer id.
 */
@Repository
public class ChatSessionRepository {

    private final JdbcClient jdbc;

    public ChatSessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Bind the session to the customer if it isn't bound yet. An existing binding is kept.
     * @return the customer the session is bound to
     */
    public String bind(String sessionId, String customerId) {
        try {
            insertIfMissing(sessionId, customerId);
        }
        catch (DuplicateKeyException ex) {
            // Two first messages raced: the other one bound the session, read its binding.
        }
        return customerOf(sessionId).orElseThrow();
    }

    private void insertIfMissing(String sessionId, String customerId) {
        jdbc.sql("""
                MERGE INTO chat_session t
                USING (VALUES (CAST(:sessionId AS VARCHAR(64)), CAST(:customerId AS VARCHAR(32))))
                    AS s (session_id, customer_id)
                ON t.session_id = s.session_id
                WHEN NOT MATCHED THEN
                    INSERT (session_id, customer_id, created_at)
                    VALUES (s.session_id, s.customer_id, CURRENT_TIMESTAMP)
                """)
            .param("sessionId", sessionId)
            .param("customerId", customerId)
            .update();
    }

    public Optional<String> customerOf(String sessionId) {
        return jdbc.sql("SELECT customer_id FROM chat_session WHERE session_id = :sessionId")
            .param("sessionId", sessionId)
            .query(String.class)
            .optional();
    }

}
