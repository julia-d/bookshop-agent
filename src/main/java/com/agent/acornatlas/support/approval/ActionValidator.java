package com.agent.acornatlas.support.approval;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.agent.acornatlas.support.shop.OrderRepository;
import com.agent.acornatlas.support.shop.entity.OrderDetail;
import com.agent.acornatlas.support.shop.entity.OrderLine;

/**
 * The deterministic check every proposed action passes before Sam sees it (SPEC 4.2). A
 * rejection says why, in words Hazel can pass on to the customer.
 */
@Component
public class ActionValidator {

    static final Set<String> REASONS = Set.of("DAMAGED", "NOT_RECEIVED", "WRONG_ITEM");

    /** {@code customer_order.address} is VARCHAR(300): fail here, not after Sam approved. */
    static final int MAX_ADDRESS_LENGTH = 300;

    private final OrderRepository orders;

    private final ApprovalRepository approvals;

    public ActionValidator(OrderRepository orders, ApprovalRepository approvals) {
        this.orders = orders;
        this.approvals = approvals;
    }

    public Validation validate(@Nullable ProposedAction proposed, String customerId) {
        if (proposed == null) {
            return Validation.rejected("No action was proposed.");
        }
        String orderId = proposed.orderId() == null ? ""
                : proposed.orderId().strip().replace("#", "").toUpperCase(Locale.ROOT);
        if (orderId.isEmpty()) {
            return Validation.rejected("The request names no order. Call findOrders for the order id.");
        }
        Optional<OrderDetail> found = orders.findDetail(orderId);
        if (found.isEmpty() || !found.get().customerId().equals(customerId)) {
            return Validation.rejected("Order " + orderId + " isn't one of this customer's orders.");
        }
        OrderDetail order = found.get();
        return switch (normalize(proposed.type())) {
            case "REFUND" -> refund(order, proposed);
            case "ORDER_CHANGE" -> orderChange(order, proposed);
            default -> Validation.rejected("Only a REFUND or an ORDER_CHANGE can be passed to Sam.");
        };
    }

    private Validation refund(OrderDetail order, ProposedAction proposed) {
        String reason = normalize(proposed.reason());
        if (!REASONS.contains(reason)) {
            return Validation.rejected("A refund needs one of these reasons: DAMAGED, NOT_RECEIVED or WRONG_ITEM.");
        }
        List<OrderLine> matches = matchTitle(order, proposed.bookTitle());
        if (matches.size() != 1) {
            return Validation.rejected("Order " + order.id() + " has no single book matching \""
                    + proposed.bookTitle() + "\". Its books: "
                    + order.lines().stream().map(OrderLine::title).toList() + ".");
        }
        OrderLine line = matches.get(0);
        // Each refund is for one copy: never more refunds than copies ordered
        if (approvals.countOpenOrApprovedRefunds(order.id(), line.bookId()) >= line.qty()) {
            return Validation.rejected("A refund for " + line.title() + " on order " + order.id()
                    + " has already been requested or issued for every copy ordered.");
        }
        return Validation.valid(ApprovalAction.refund(order.id(), line.bookId(), line.title(), reason, line.price()));
    }

    private Validation orderChange(OrderDetail order, ProposedAction proposed) {
        if (!"PROCESSING".equals(order.status())) {
            return Validation.rejected("Order " + order.id() + " is " + order.status().toLowerCase(Locale.ROOT)
                    + ", so it can no longer be changed.");
        }
        String change = normalize(proposed.change());
        if (change.equals("CANCEL")) {
            return Validation.valid(ApprovalAction.orderChange(order.id(), ApprovalAction.Change.CANCEL, null));
        }
        if (change.equals("ADDRESS")) {
            String address = proposed.newAddress() == null ? "" : proposed.newAddress().strip();
            if (address.isEmpty()) {
                return Validation.rejected("An address change needs the new delivery address.");
            }
            if (address.length() > MAX_ADDRESS_LENGTH) {
                return Validation.rejected("The new delivery address is too long.");
            }
            return Validation.valid(ApprovalAction.orderChange(order.id(), ApprovalAction.Change.ADDRESS, address));
        }
        return Validation.rejected("An order change is either CANCEL or ADDRESS.");
    }

    /** Exact title first (ignoring case), else the lines whose title contains it. */
    private static List<OrderLine> matchTitle(OrderDetail order, @Nullable String title) {
        String wanted = title == null ? "" : title.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            return List.of();
        }
        List<OrderLine> exact = order.lines()
            .stream()
            .filter(line -> line.title().toLowerCase(Locale.ROOT).equals(wanted))
            .toList();
        return !exact.isEmpty() ? exact
                : order.lines().stream().filter(line -> line.title().toLowerCase(Locale.ROOT).contains(wanted)).toList();
    }

    /** "order change" / "order-change" → "ORDER_CHANGE". */
    private static String normalize(@Nullable String value) {
        return value == null ? "" : value.strip().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
    }

}
