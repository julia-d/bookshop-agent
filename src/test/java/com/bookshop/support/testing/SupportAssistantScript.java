package com.bookshop.support.testing;

import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * The support assistant's structured answers ({@code SupportAssistantReply}) as the model writes
 * them, for scripting the {@code ScriptedChatModel}. Its follow-ups after the staff decision are
 * plain text.
 */
public final class SupportAssistantScript {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SupportAssistantScript() {
    }

    /** A reply without a proposed action. */
    public static String says(String reply) {
        return JSON.writeValueAsString(Map.of("reply", reply));
    }

    public static String proposesRefund(String reply, String orderId, String bookTitle, String reason) {
        return proposes(reply, Map.of("type", "REFUND", "orderId", orderId, "bookTitle", bookTitle, "reason", reason));
    }

    public static String proposesCancel(String reply, String orderId) {
        return proposes(reply, Map.of("type", "ORDER_CHANGE", "orderId", orderId, "change", "CANCEL"));
    }

    public static String proposesAddress(String reply, String orderId, String newAddress) {
        return proposes(reply,
                Map.of("type", "ORDER_CHANGE", "orderId", orderId, "change", "ADDRESS", "newAddress", newAddress));
    }

    private static String proposes(String reply, Map<String, String> action) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("reply", reply);
        answer.put("action", action);
        return JSON.writeValueAsString(answer);
    }

}
