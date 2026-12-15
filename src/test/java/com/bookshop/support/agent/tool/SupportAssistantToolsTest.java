package com.bookshop.support.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;

import com.bookshop.support.session.ChatSessionRepository;
import com.bookshop.support.shop.dto.FaqEntryDto;
import com.bookshop.support.shop.dto.OrderSummaryDto;
import com.bookshop.support.shop.dto.TrackingDto;
import com.bookshop.support.testing.OfflineSpringBootTest;

/**
 * The support assistant's tools, called directly with the tool context a run gives them: the
 * customer comes from the session id of the run, never from the model.
 */
@OfflineSpringBootTest
class SupportAssistantToolsTest {

    @Autowired
    SupportAssistantTools tools;

    @Autowired
    ChatSessionRepository sessions;

    @Autowired
    SessionService sessionService;

    @BeforeEach
    void bindSessions() {
        sessions.bind("tools-maya", "maya");
        sessions.bind("tools-daniel", "daniel");
    }

    @Test
    void findOrdersListsOnlyTheSessionCustomersOrders() {
        assertThat(tools.findOrders(toolContext("tools-maya"))).extracting(OrderSummaryDto::id)
            .containsExactly("AA-1043", "AA-1042");
        assertThat(tools.findOrders(toolContext("tools-maya")))
            .filteredOn(order -> order.id().equals("AA-1042"))
            .singleElement()
            .satisfies(order -> {
                assertThat(order.status()).isEqualTo("DELAYED");
                assertThat(order.titles()).containsExactly("Clouds for Curious Kids", "Stars for Small Explorers");
            });
        assertThat(tools.findOrders(toolContext("tools-daniel"))).extracting(OrderSummaryDto::id)
            .containsExactly("AA-1044");
    }

    @Test
    void trackShipmentGivesTheCarriersLastScan() {
        TrackingDto tracking = tools.trackShipment(" #aa-1042 ", toolContext("tools-maya"));

        assertThat(tracking.orderId()).isEqualTo("AA-1042");
        assertThat(tracking.status()).isEqualTo("DELAYED");
        assertThat(tracking.carrier()).isEqualTo("Parcelway");
        assertThat(tracking.trackingNo()).isEqualTo("PW-88231407");
        assertThat(tracking.lastScanDaysAgo()).isEqualTo(6);
        assertThat(tracking.estimatedDelivery()).isEqualTo(LocalDate.now().plusDays(2));
    }

    @Test
    void trackShipmentRejectsAnotherCustomersOrder() {
        assertThatIllegalArgumentException().isThrownBy(() -> tools.trackShipment("AA-1044", toolContext("tools-maya")))
            .withMessageContaining("No order AA-1044 found for this customer");
    }

    @Test
    void trackShipmentRejectsAnUnknownOrder() {
        assertThatIllegalArgumentException().isThrownBy(() -> tools.trackShipment("AA-9999", toolContext("tools-maya")))
            .withMessageContaining("No order AA-9999");
    }

    @Test
    void trackShipmentWithoutAnOrderIdSaysWhatIsMissing() {
        for (String missing : new String[] { null, "", "  ", "#" }) {
            assertThatIllegalArgumentException()
                .isThrownBy(() -> tools.trackShipment(missing, toolContext("tools-maya")))
                .withMessage(SupportAssistantTools.MISSING_ORDER_ID);
        }
        assertThat(SupportAssistantTools.MISSING_ORDER_ID).as("no real order id in the message")
            .doesNotContainPattern("AA-\\d*[1-9]\\d*");
    }

    @Test
    void anOrderNotShippedYetHasNoCarrier() {
        TrackingDto tracking = tools.trackShipment("AA-1044", toolContext("tools-daniel"));

        assertThat(tracking.status()).isEqualTo("PROCESSING");
        assertThat(tracking.carrier()).isNull();
        assertThat(tracking.lastScanDaysAgo()).isNull();
    }

    @Test
    void aSessionWithoutCustomerIsRefused() {
        assertThatIllegalStateException().isThrownBy(() -> tools.findOrders(toolContext("tools-unbound")))
            .withMessageContaining("has no customer");
    }

    @Test
    void searchFaqReturnsTheTopTwo() {
        assertThat(tools.searchFaq("how long does shipping take")).hasSizeLessThanOrEqualTo(2)
            .first()
            .extracting(FaqEntryDto::title)
            .isEqualTo("Shipping times and delivery");
    }

    @Test
    void conversationSearchLooksOnlyInTheRunsSession() {
        sessionService.create(CreateSessionRequest.builder().id("tools-recall-a").build());
        sessionService.appendMessage("tools-recall-a", new UserMessage("I'll return it, it was a duplicate gift."));
        sessionService.create(CreateSessionRequest.builder().id("tools-recall-b").build());
        sessionService.appendMessage("tools-recall-b", new UserMessage("I placed a duplicate order by mistake."));

        assertThat(tools.conversationSearch("duplicate", toolContext("tools-recall-a"))).contains("duplicate gift")
            .doesNotContain("duplicate order");
    }

    @Test
    void conversationSearchNeedsAKeyword() {
        assertThat(tools.conversationSearch(" , ", toolContext("tools-maya")))
            .contains("needs at least one keyword");
    }

    private static ToolContext toolContext(String sessionId) {
        ExecutionContext context = ExecutionContext.root(new RunIdentification(sessionId, "run-1"),
                ExecutionPipeline.builder().build());
        return new ToolContext(Map.of(ExecutionContext.KEY, context));
    }

}
