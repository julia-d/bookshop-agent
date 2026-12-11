package com.agent.acornatlas.support.agent.graph;

import org.springframework.util.StringUtils;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import com.agent.acornatlas.support.agent.graph.step.HazelReply;

/**
 * The conditions and transformers on the support graph's edges, and the notes they write for
 * Hazel. All pure: a resumed run follows its edges again.
 */
final class GraphEdges {

    private static final String PLAIN_TEXT = "Answer in plain text only: no JSON, no action, no tools.";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private GraphEdges() {
    }

    /**
     * Whether Hazel proposed an action. A small model often sends an empty {@code "action": {}}
     * for "no action": that is no proposal, not an invalid one.
     */
    static boolean proposes(HazelReply reply) {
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
     * Hazel's follow-up as plain text. Her earlier turns in the chat are JSON, so she may answer
     * in that shape too: keep only the reply.
     */
    static String plainText(String text) {
        String trimmed = text.strip();
        if (trimmed.startsWith("{")) {
            try {
                HazelReply reply = JSON.readValue(trimmed, HazelReply.class);
                if (StringUtils.hasText(reply.reply())) {
                    return reply.reply();
                }
            }
            catch (JacksonException ex) {
                // Not her JSON answer after all
            }
        }
        return text;
    }

}
