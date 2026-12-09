package com.agent.acornatlas.support.shop;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read access to orders and shipments. Every query filters by customer, so a customer only
 * ever sees their own orders.
 */
@Repository
public class OrderRepository {

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The customer's orders, newest first, each with its book titles.
     */
    public List<OrderSummary> findByCustomer(String customerId) {
        Map<String, OrderRow> orders = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT o.id, o.ordered_at, o.status, b.title
                FROM customer_order o
                JOIN order_line l ON l.order_id = o.id
                JOIN book b ON b.id = l.book_id
                WHERE o.customer_id = :customerId
                ORDER BY o.ordered_at DESC, o.id, b.title
                """)
            .param("customerId", customerId)
            .query(rs -> {
                String id = rs.getString("id");
                LocalDate orderedOn = toDate(rs.getTimestamp("ordered_at"));
                String status = rs.getString("status");
                orders.computeIfAbsent(id, key -> new OrderRow(key, orderedOn, status, new ArrayList<>()))
                    .titles()
                    .add(rs.getString("title"));
            });
        return orders.values()
            .stream()
            .map(o -> new OrderSummary(o.id(), o.orderedOn(), o.status(), List.copyOf(o.titles())))
            .toList();
    }

    /**
     * Tracking for the order, if it belongs to the customer.
     */
    public Optional<Tracking> findTracking(String orderId, String customerId) {
        return jdbc.sql("""
                SELECT o.id, o.status, s.carrier, s.tracking_no, s.last_event, s.last_event_at, s.eta
                FROM customer_order o
                LEFT JOIN shipment s ON s.order_id = o.id
                WHERE o.id = :orderId AND o.customer_id = :customerId
                """)
            .param("orderId", orderId)
            .param("customerId", customerId)
            .query((rs, row) -> {
                LocalDate lastScanOn = toDate(rs.getTimestamp("last_event_at"));
                Date eta = rs.getDate("eta");
                return new Tracking(rs.getString("id"), rs.getString("status"), rs.getString("carrier"),
                        rs.getString("tracking_no"), rs.getString("last_event"), lastScanOn,
                        lastScanOn == null ? null : (int) ChronoUnit.DAYS.between(lastScanOn, LocalDate.now()),
                        eta == null ? null : eta.toLocalDate());
            })
            .optional();
    }

    private static LocalDate toDate(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toLocalDate();
    }

    private record OrderRow(String id, LocalDate orderedOn, String status, List<String> titles) {
    }

}
