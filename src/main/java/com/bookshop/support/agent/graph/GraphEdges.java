package com.bookshop.support.agent.graph;

import org.springframework.util.StringUtils;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import com.bookshop.support.agent.graph.step.SupportAssistantReply;

/**
 * The conditions and transformers on the support graph's edges, and the notes they write for
 * the support assistant. All pure: a resumed run follows its edges again.
 */
final class GraphEdges {

    private static final String PLAIN_TEXT = "Answer in plain text only: no JSON, no action, no tools.";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private GraphEdges() {
    }

    /**
     * Whether the support assistant proposed an action. A small model often sends an empty {@code
     * "action": {}} for "no action": that is no proposal, not an invalid one.
     */
    static boolean proposes(SupportAssistantReply reply) {
        return reply.action() != null && StringUtils.hasText(reply.action().type());
    }

    static String followUpNote(String outcome) {
        return "[Shop system note, not from the customer] " + outcome
                + " Write a short reply to the customer about this. Promise nothing beyond this note and "
                + "offer no vouchers or discounts. " + PLAIN_TEXT;
    }

    static String explainNote(String rejection) {
        return "[Shop system note, not from the customer] The request could not be passed to Sam: " + rejection
                + " Explain this kindly to the customer in a short reply, and don't promise anything. " + PLAIN_TEXT;
    }

    /**
     * The support assistant's follow-up as plain text. Its earlier turns in the chat are JSON, so
     * it may answer in that shape too: keep only the reply.
     */
    static String plainText(String text) {
        String trimmed = text.strip();
        if (trimmed.startsWith("{")) {
            try {
                SupportAssistantReply reply = JSON.readValue(trimmed, SupportAssistantReply.class);
                if (StringUtils.hasText(reply.reply())) {
                    return reply.reply();
                }
            }
            catch (JacksonException ex) {
                // Not its JSON answer after all
            }
        }
        return text;
    }

}
