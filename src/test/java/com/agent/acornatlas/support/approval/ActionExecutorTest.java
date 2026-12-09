package com.agent.acornatlas.support.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

import com.agent.acornatlas.support.shop.OrderRepository;
import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

/**
 * Carrying out decided actions: only after approval, never twice, never on an order that
 * shipped meanwhile. Each test uses its own order, so the seed orders stay as they are.
 */
@OfflineSpringBootTest
@DirtiesContext
class ActionExecutorTest {

    @Autowired
    ActionExecutor executor;

    @Autowired
    ApprovalRepository approvals;

    @Autowired
    RefundRepository refunds;

    @Autowired
    OrderRepository orders;

    @Autowired
    JdbcClient jdbc;

    @Test
    void anApprovedCancelCancelsOnceEvenIfExecutedTwice() {
        String order = processingOrder();
        long id = request(ApprovalAction.orderChange(order, ApprovalAction.Change.CANCEL, null));

        ActionOutcome first = executor.execute(new StaffDecision(id, true, null));
        ActionOutcome again = executor.execute(new StaffDecision(id, true, null));

        assertThat(orders.findDetail(order).orElseThrow().status()).isEqualTo("CANCELLED");
        assertThat(first.note()).endsWith("It is done.");
        assertThat(again.note()).endsWith("It is done.");
    }

    @Test
    void aDeclinedChangeLeavesTheOrderAlone() {
        String order = processingOrder();
        long id = request(ApprovalAction.orderChange(order, ApprovalAction.Change.ADDRESS, "New Road 1"));

        ActionOutcome outcome = executor.execute(new StaffDecision(id, false, "Address unclear"));

        assertThat(orders.findDetail(order).orElseThrow().address()).isEqualTo("Old Road 9");
        assertThat(outcome.note()).startsWith("Sam declined").contains("Nothing was changed", "Address unclear");
    }

    @Test
    void anOrderThatShippedMeanwhileIsNotChanged() {
        String order = processingOrder();
        long id = request(ApprovalAction.orderChange(order, ApprovalAction.Change.CANCEL, null));
        jdbc.sql("UPDATE customer_order SET status = 'SHIPPED' WHERE id = :id").param("id", order).update();

        ActionOutcome outcome = executor.execute(new StaffDecision(id, true, null));

        assertThat(orders.findDetail(order).orElseThrow().status()).isEqualTo("SHIPPED");
        assertThat(outcome.note()).contains("the order is now shipped, so it could not be changed");
    }

    @Test
    void anApprovedRefundIsCreatedOnceEvenIfExecutedTwice() {
        String order = processingOrder();
        long id = request(ApprovalAction.refund(order, "first-science-lab", "My First Science Lab", "DAMAGED",
                new BigDecimal("9.99")));

        executor.execute(new StaffDecision(id, true, null));
        executor.execute(new StaffDecision(id, true, null));

        assertThat(refunds.findByApproval(id)).singleElement()
            .satisfies(refund -> assertThat(refund.amount()).isEqualByComparingTo("9.99"));
    }

    @Test
    void aDeclinedRefundCreatesNothing() {
        String order = processingOrder();
        long id = request(ApprovalAction.refund(order, "first-science-lab", "My First Science Lab", "DAMAGED",
                new BigDecimal("9.99")));

        executor.execute(new StaffDecision(id, false, null));

        assertThat(refunds.findByApproval(id)).isEmpty();
    }

    /** A PROCESSING order of Daniel's with 3 copies of one book. */
    private String processingOrder() {
        String id = "T-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("""
                INSERT INTO customer_order (id, customer_id, status, ordered_at, address)
                VALUES (:id, 'daniel', 'PROCESSING', CURRENT_TIMESTAMP, 'Old Road 9')
                """).param("id", id).update();
        jdbc.sql("INSERT INTO order_line (order_id, book_id, qty) VALUES (:id, 'first-science-lab', 3)")
            .param("id", id)
            .update();
        return id;
    }

    private long request(ApprovalAction action) {
        return approvals.createOnce("exec-session", "daniel", "run-" + UUID.randomUUID(), action);
    }

}
