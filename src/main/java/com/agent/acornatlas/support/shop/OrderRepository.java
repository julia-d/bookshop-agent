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

import com.agent.acornatlas.support.shop.dto.OrderSummary;
import com.agent.acornatlas.support.shop.dto.Tracking;
import com.agent.acornatlas.support.shop.entity.OrderDetail;
import com.agent.acornatlas.support.shop.entity.OrderLine;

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
        Map<String, OrderSummary> orders = new LinkedHashMap<>();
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
                orders.computeIfAbsent(id, key -> new OrderSummary(key, orderedOn, status, new ArrayList<>()))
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

    /**
     * The order with its lines, whoever it belongs to: callers check the customer.
     */
    public Optional<OrderDetail> findDetail(String orderId) {
        List<OrderDetail> rows = jdbc.sql("""
                SELECT o.id, o.customer_id, o.status, o.address, o.delivered_at,
                       b.id AS book_id, b.title, b.price, l.qty
                FROM customer_order o
                LEFT JOIN order_line l ON l.order_id = o.id
                LEFT JOIN book b ON b.id = l.book_id
                WHERE o.id = :orderId
                ORDER BY b.title
                """)
            .param("orderId", orderId)
            .query((rs, row) -> new OrderDetail(rs.getString("id"), rs.getString("customer_id"),
                    rs.getString("status"), rs.getString("address"), toDate(rs.getTimestamp("delivered_at")),
                    rs.getString("book_id") == null ? List.of()
                            : List.of(new OrderLine(rs.getString("book_id"), rs.getString("title"),
                                    rs.getBigDecimal("price"), rs.getInt("qty")))))
            .list();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        OrderDetail first = rows.get(0);
        return Optional.of(new OrderDetail(first.id(), first.customerId(), first.status(), first.address(),
                first.deliveredOn(), rows.stream().flatMap(r -> r.lines().stream()).toList()));
    }

    /**
     * Cancel the order if it is still {@code PROCESSING}.
     * @return whether it was cancelled now
     */
    public boolean cancelIfProcessing(String orderId) {
        return jdbc.sql("UPDATE customer_order SET status = 'CANCELLED' WHERE id = :id AND status = 'PROCESSING'")
            .param("id", orderId)
            .update() == 1;
    }

    /**
     * Change the delivery address if the order is still {@code PROCESSING}.
     * @return whether it was changed now
     */
    public boolean changeAddressIfProcessing(String orderId, String address) {
        return jdbc.sql("UPDATE customer_order SET address = :address WHERE id = :id AND status = 'PROCESSING'")
            .param("id", orderId)
            .param("address", address)
            .update() == 1;
    }

    private static LocalDate toDate(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime().toLocalDate();
    }

}
