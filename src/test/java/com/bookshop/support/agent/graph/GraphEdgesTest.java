package com.bookshop.support.agent.graph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.bookshop.support.agent.graph.step.SupportAssistantReply;
import com.bookshop.support.approval.ProposedAction;

class GraphEdgesTest {

    @Test
    void onlyAnActionWithATypeIsAProposal() {
        assertThat(GraphEdges.proposes(new SupportAssistantReply("Hi", null))).isFalse();
        ProposedAction empty = new ProposedAction(null, null, null, null, null, null);
        assertThat(GraphEdges.proposes(new SupportAssistantReply("Hi", empty)))
            .as("the empty action a small model sends for no action")
            .isFalse();
        assertThat(GraphEdges.proposes(new SupportAssistantReply("Hi",
                new ProposedAction("REFUND", "AA-1043", "Tiny Engineers", "DAMAGED", null, null))))
            .isTrue();
    }

    @Test
    void plainTextKeepsOnlyTheReplyOfAJsonAnswer() {
        assertThat(GraphEdges.plainText(" {\"reply\":\"Your refund is on its way.\",\"action\":null} "))
            .isEqualTo("Your refund is on its way.");
        assertThat(GraphEdges.plainText("Your refund is on its way.")).isEqualTo("Your refund is on its way.");
        assertThat(GraphEdges.plainText("{not json")).isEqualTo("{not json");
        assertThat(GraphEdges.plainText("{\"reply\":\"\"}")).as("no reply to keep").isEqualTo("{\"reply\":\"\"}");
    }

    @Test
    void theNotesAskForPlainText() {
        assertThat(GraphEdges.followUpNote("The refund of £15.99 was issued."))
            .startsWith("[Shop system note, not from the customer] The refund of £15.99 was issued.")
            .endsWith("Answer in plain text only: no JSON, no action, no tools.");
        assertThat(GraphEdges.explainNote("Order AA-9999 isn't yours."))
            .contains("could not be passed to Sam: Order AA-9999 isn't yours.")
            .endsWith("Answer in plain text only: no JSON, no action, no tools.");
    }

}
