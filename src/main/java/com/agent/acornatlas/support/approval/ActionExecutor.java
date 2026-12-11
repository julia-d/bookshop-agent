package com.agent.acornatlas.support.approval;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.agent.acornatlas.support.approval.entity.ApprovalRequest;
import com.agent.acornatlas.support.shop.OrderRepository;
import com.agent.acornatlas.support.shop.entity.OrderDetail;

/**
 * Carries out an approved action, deterministically, after Sam's decision (SPEC 4.2). Never
 * called by the model. Idempotent: the step that calls it runs again if the app stops before
 * the next checkpoint, so running it twice changes nothing more.
 */
@Component
public class ActionExecutor {

    private final ApprovalRepository approvals;

    private final RefundRepository refunds;

    private final OrderRepository orders;

    public ActionExecutor(ApprovalRepository approvals, RefundRepository refunds, OrderRepository orders) {
        this.approvals = approvals;
        this.refunds = refunds;
        this.orders = orders;
    }

    public ActionOutcome execute(StaffDecision decision) {
        ApprovalRequest request = approvals.findById(decision.approvalId()).orElseThrow();
        ApprovalAction action = request.action();
        String note = StringUtils.hasText(decision.note()) ? " Sam's note: " + decision.note().strip() : "";
        if (!decision.approved()) {
            return new ActionOutcome("Sam declined the " + action.describe() + ". Nothing was changed." + note);
        }
        return new ActionOutcome(switch (action.type()) {
            case REFUND -> refund(request);
            case ORDER_CHANGE -> orderChange(action);
        } + note);
    }

    private String refund(ApprovalRequest request) {
        ApprovalAction action = request.action();
        refunds.createOnce(request.id(), action.orderId(), action.bookId(), action.reason(), action.amount());
        return "Sam approved the " + action.describe() + ". A refund of " + action.amount() + " has been issued.";
    }

    private String orderChange(ApprovalAction action) {
        boolean changed = action.change() == ApprovalAction.Change.CANCEL ? orders.cancelIfProcessing(action.orderId())
                : orders.changeAddressIfProcessing(action.orderId(), action.newAddress());
        OrderDetail order = orders.findDetail(action.orderId()).orElseThrow();
        // Done now, or by an earlier run of this step
        boolean done = changed || (action.change() == ApprovalAction.Change.CANCEL ? "CANCELLED".equals(order.status())
                : action.newAddress().equals(order.address()));
        if (done) {
            return "Sam approved the " + action.describe() + ". It is done.";
        }
        return "Sam approved the " + action.describe() + ", but the order is now "
                + order.status().toLowerCase(java.util.Locale.ROOT) + ", so it could not be changed.";
    }

}
