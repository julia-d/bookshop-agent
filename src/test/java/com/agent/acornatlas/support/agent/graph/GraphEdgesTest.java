package com.agent.acornatlas.support.agent.graph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.agent.acornatlas.support.agent.graph.step.HazelReply;
import com.agent.acornatlas.support.approval.ProposedAction;

class GraphEdgesTest {

    @Test
    void onlyAnActionWithATypeIsAProposal() {
        assertThat(GraphEdges.proposes(new HazelReply("Hi", null))).isFalse();
        assertThat(GraphEdges.proposes(new HazelReply("Hi", new ProposedAction(null, null, null, null, null, null))))
            .as("the empty action a small model sends for no action")
            .isFalse();
        assertThat(GraphEdges.proposes(new HazelReply("Hi",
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
