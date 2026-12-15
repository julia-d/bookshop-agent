package com.bookshop.support.agent.tool;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.session.tool.SessionRecallTools;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.bookshop.support.session.ChatSessionRepository;
import com.bookshop.support.shop.Faq;
import com.bookshop.support.shop.OrderRepository;
import com.bookshop.support.shop.dto.FaqEntryDto;
import com.bookshop.support.shop.dto.OrderSummaryDto;
import com.bookshop.support.shop.dto.TrackingDto;

/**
 * The support assistant's read-only tools. The customer is never a tool parameter: each tool reads
 * the {@link ExecutionContext} of the run from the {@link ToolContext} and maps its session id to
 * the customer the session is bound to.
 */
@Component
public class SupportAssistantTools {

    /** No order data in it: the format only, never a real order id. */
    public static final String MISSING_ORDER_ID = "The orderId argument is missing. Call trackShipment again with only "
            + "orderId, set to an order id from findOrders (format AA-0000).";

    private final OrderRepository orders;

    private final Faq faq;

    private final ChatSessionRepository sessions;

    private final SessionRecallTools recall;

    public SupportAssistantTools(OrderRepository orders, Faq faq, ChatSessionRepository sessions,
            SessionRecallTools recall) {
        this.orders = orders;
        this.faq = faq;
        this.sessions = sessions;
        this.recall = recall;
    }

    @Tool(description = "List the current customer's orders: order id, order date, status and book titles.")
    public List<OrderSummaryDto> findOrders(ToolContext toolContext) {
        return orders.findByCustomer(customerId(toolContext));
    }

    @Tool(description = "Track the shipment of one of the current customer's orders: carrier, last scan, "
            + "estimated delivery.")
    public TrackingDto trackShipment(@ToolParam(description = "The order id, like AA-1042") String orderId,
            ToolContext toolContext) {
        String id = normalize(orderId);
        if (id.isEmpty()) {
            // Small models fill in other fields and leave the id out; "no order found" sent them
            // looping
            throw new ToolRefusal(MISSING_ORDER_ID);
        }
        return orders.findTracking(id, customerId(toolContext))
            .orElseThrow(() -> new ToolRefusal(
                    "No order " + id + " found for this customer. Call findOrders to see their orders."));
    }

    @Tool(description = "Search the shop FAQ (shipping, returns, damaged items, pre-orders, school orders, "
            + "gift wrapping, book picks). Returns the two best entries.")
    public List<FaqEntryDto> searchFaq(@ToolParam(description = "The customer's question, in a few words")
            String question) {
        return faq.search(question);
    }

    /**
     * Wraps {@link SessionRecallTools}, which looks for its own session-id key in the tool
     * context; {@code ChatClientAgent} only puts the {@link ExecutionContext} there.
     */
    @Tool(name = "conversation_search", description = "Search this chat's earlier messages, including ones you "
            + "can no longer see, for keywords. Returns the matching messages.")
    public String conversationSearch(@ToolParam(description = "A few keywords, separated by commas, like "
            + "'return, duplicate'") String keywords, ToolContext toolContext) {
        return recall.conversationSearch(keywords, null, null,
                new ToolContext(Map.of(SessionRecallTools.SESSION_ID_CONTEXT_KEY, sessionId(toolContext))));
    }

    private String customerId(ToolContext toolContext) {
        String sessionId = sessionId(toolContext);
        return sessions.customerOf(sessionId)
            .orElseThrow(() -> new IllegalStateException("This chat has no customer"));
    }

    private static String sessionId(ToolContext toolContext) {
        ExecutionContext context = (toolContext != null ? ExecutionContext.from(toolContext.getContext()) : null);
        if (context == null) {
            throw new IllegalStateException("No agent run in the tool context");
        }
        return context.getRunId().sessionId();
    }

    /** "#aa-1042 " → "AA-1042". */
    static String normalize(String orderId) {
        return (orderId == null ? "" : orderId).strip().replace("#", "").toUpperCase(Locale.ROOT);
    }

}
