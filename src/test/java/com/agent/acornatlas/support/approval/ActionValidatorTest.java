package com.agent.acornatlas.support.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

/**
 * Every rule of SPEC 4.2, against the seed data: Maya has AA-1042 (delayed, two books) and
 * AA-1043 (delivered), Daniel AA-1044 (processing), Priya AA-1045 (shipped).
 */
@OfflineSpringBootTest
class ActionValidatorTest {

    @Autowired
    ActionValidator validator;

    @Autowired
    ApprovalRepository approvals;

    @Test
    void aRefundResolvesTheBookAndOneCopysPrice() {
        Validation validation = validator.validate(refund("AA-1043", "Tiny Engineers: Bridges & Towers", "DAMAGED"),
                "maya");

        assertThat(validation.passed()).isTrue();
        assertThat(validation.action()).isEqualTo(new ApprovalAction(ApprovalAction.Type.REFUND, "AA-1043",
                "tiny-engineers", "Tiny Engineers: Bridges & Towers", "DAMAGED", new BigDecimal("15.99"), null, null));
    }

    @Test
    void aRefundToleratesCaseAShortTitleAndAHashInTheOrderId() {
        Validation validation = validator
            .validate(new ProposedAction("refund", "#aa-1043", "tiny engineers", "damaged", null, null), "maya");

        assertThat(validation.passed()).isTrue();
        assertThat(validation.action().bookId()).isEqualTo("tiny-engineers");
        assertThat(validation.action().reason()).isEqualTo("DAMAGED");
    }

    @Test
    void aRefundIsForOneCopyEvenWhenTheOrderHasMore() {
        // AA-1044 has 12 copies of My First Science Lab
        Validation validation = validator.validate(refund("AA-1044", "My First Science Lab", "DAMAGED"), "daniel");

        assertThat(validation.action().amount()).isEqualByComparingTo("9.99");
    }

    @Test
    void noMoreRefundsThanCopiesOrdered() {
        ApprovalAction refund = ApprovalAction.refund("AA-1042", "clouds-curious-kids", "Clouds for Curious Kids",
                "NOT_RECEIVED", new BigDecimal("1"));
        long id = approvals.createOnce("validator-session", "maya", "validator-run", refund);
        try {
            assertThat(validator.validate(refund("AA-1042", "Clouds for Curious Kids", "NOT_RECEIVED"), "maya")
                .rejection()).contains("already been requested or issued for every copy ordered");
            approvals.decide(id, false, null);
            // A declined request doesn't count
            assertThat(validator.validate(refund("AA-1042", "Clouds for Curious Kids", "NOT_RECEIVED"), "maya")
                .passed()).isTrue();
        }
        finally {
            approvals.decide(id, false, null);
        }
    }

    @Test
    void aProposalWithoutAnOrderIdIsRejected() {
        assertThat(validator.validate(new ProposedAction("REFUND", " ", "Tiny Engineers", "DAMAGED", null, null),
                "maya").rejection()).startsWith("The request names no order.");
    }

    @Test
    void aTooLongAddressIsRejectedBeforeSamSeesIt() {
        assertThat(validator.validate(address("AA-1044", "x".repeat(301)), "daniel").rejection())
            .isEqualTo("The new delivery address is too long.");
    }

    @Test
    void anotherCustomersOrderIsRejected() {
        assertThat(validator.validate(cancel("AA-1044"), "maya").rejection())
            .isEqualTo("Order AA-1044 isn't one of this customer's orders.");
    }

    @Test
    void anUnknownOrderIsRejected() {
        assertThat(validator.validate(cancel("AA-9999"), "maya").rejection())
            .isEqualTo("Order AA-9999 isn't one of this customer's orders.");
    }

    @Test
    void aTitleNotOnTheOrderIsRejected() {
        assertThat(validator.validate(refund("AA-1043", "Clouds for Curious Kids", "DAMAGED"), "maya").rejection())
            .contains("has no single book matching \"Clouds for Curious Kids\"")
            .contains("Tiny Engineers: Bridges & Towers");
    }

    @Test
    void aTitleMatchingTwoBooksIsRejected() {
        // Both books of AA-1042 contain "for"
        assertThat(validator.validate(refund("AA-1042", "for", "NOT_RECEIVED"), "maya").passed()).isFalse();
    }

    @Test
    void aReasonOutsideTheAllowedOnesIsRejected() {
        assertThat(validator.validate(refund("AA-1043", "Tiny Engineers", "CHANGED_MIND"), "maya").rejection())
            .contains("DAMAGED, NOT_RECEIVED or WRONG_ITEM");
    }

    @Test
    void aShippedOrderCanNoLongerBeChanged() {
        assertThat(validator.validate(cancel("AA-1045"), "priya").rejection())
            .isEqualTo("Order AA-1045 is shipped, so it can no longer be changed.");
    }

    @Test
    void aDeliveredOrderCanNoLongerBeChanged() {
        assertThat(validator.validate(cancel("AA-1043"), "maya").passed()).isFalse();
    }

    @Test
    void aProcessingOrderCanBeCancelled() {
        assertThat(validator.validate(cancel("AA-1044"), "daniel").action())
            .isEqualTo(new ApprovalAction(ApprovalAction.Type.ORDER_CHANGE, "AA-1044", null, null, null, null,
                    ApprovalAction.Change.CANCEL, null));
    }

    @Test
    void anAddressChangeNeedsAnAddress() {
        assertThat(validator.validate(address("AA-1044", "  "), "daniel").rejection())
            .isEqualTo("An address change needs the new delivery address.");
        assertThat(validator.validate(address("AA-1044", " 5 Orchard Road "), "daniel").action().newAddress())
            .isEqualTo("5 Orchard Road");
    }

    @Test
    void anUnknownChangeOrTypeIsRejected() {
        assertThat(validator.validate(new ProposedAction("ORDER_CHANGE", "AA-1044", null, null, "SWAP", null), "daniel")
            .passed()).isFalse();
        assertThat(validator.validate(new ProposedAction("VOUCHER", "AA-1044", null, null, null, null), "daniel")
            .rejection()).isEqualTo("Only a REFUND or an ORDER_CHANGE can be passed to Sam.");
        assertThat(validator.validate(null, "daniel").passed()).isFalse();
    }

    private static ProposedAction refund(String orderId, String title, String reason) {
        return new ProposedAction("REFUND", orderId, title, reason, null, null);
    }

    private static ProposedAction cancel(String orderId) {
        return new ProposedAction("ORDER_CHANGE", orderId, null, null, "CANCEL", null);
    }

    private static ProposedAction address(String orderId, String address) {
        return new ProposedAction("ORDER_CHANGE", orderId, null, null, "ADDRESS", address);
    }

}
