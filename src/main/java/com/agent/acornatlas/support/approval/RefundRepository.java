package com.agent.acornatlas.support.approval;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Refunds (SPEC 6.7). One approval refunds at most once: {@code approval_id} is unique.
 */
@Repository
public class RefundRepository {

    private final JdbcClient jdbc;

    public RefundRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Refund(long approvalId, String orderId, String bookId, String reason, BigDecimal amount,
            String status) {
    }

    /** Create the approval's refund unless it already exists. */
    public void createOnce(long approvalId, String orderId, String bookId, String reason, BigDecimal amount) {
        try {
            jdbc.sql("""
                    INSERT INTO refund (approval_id, order_id, book_id, reason, amount, status, created_at)
                    SELECT :approvalId, :orderId, :bookId, :reason, :amount, 'ISSUED', :now
                    WHERE NOT EXISTS (SELECT 1 FROM refund WHERE approval_id = :approvalId)
                    """)
                .param("approvalId", approvalId)
                .param("orderId", orderId)
                .param("bookId", bookId)
                .param("reason", reason)
                .param("amount", amount)
                .param("now", Timestamp.from(Instant.now()))
                .update();
        }
        catch (DuplicateKeyException ex) {
            // A concurrent insert won: still exactly one refund
        }
    }

    public List<Refund> findByApproval(long approvalId) {
        return jdbc.sql("""
                SELECT approval_id, order_id, book_id, reason, amount, status FROM refund
                WHERE approval_id = :approvalId
                """)
            .param("approvalId", approvalId)
            .query(Refund.class)
            .list();
    }

}
