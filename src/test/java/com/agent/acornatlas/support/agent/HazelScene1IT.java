package com.agent.acornatlas.support.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Demo scene 1 against the real model ({@code ./mvnw -q verify -Pollama}). Loose checks
 * only: the right tool for the right order, and a clean reply. Never exact wording.
 */
@Tag("ollama")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:scene1;DB_CLOSE_DELAY=-1")
class HazelScene1IT {

    @Autowired
    SupportDesk supportDesk;

    @Test
    void hazelTracksTheDelayedOrder() {
        long start = System.nanoTime();
        ChatTurn turn = supportDesk.handle("scene1-" + UUID.randomUUID(), "maya", """
                Where is my order? It's been a week. Oh, and I'll want to return Clouds for Curious Kids, \
                it was a duplicate gift.""");
        long seconds = (System.nanoTime() - start) / 1_000_000_000;

        System.out.println("[scene1] " + seconds + " s, tool calls:");
        turn.toolCalls().forEach(call -> System.out.println("[scene1]   " + call.name() + " " + call.arguments()));
        System.out.println("[scene1] reply: " + turn.reply());

        assertThat(turn.reply()).isNotBlank().isNotEqualTo(SupportDesk.TROUBLE_REPLY).doesNotContain("</think>");
        assertThat(turn.toolCalls()).as("trackShipment called for AA-1042")
            .anySatisfy(call -> {
                assertThat(call.name()).isEqualTo("trackShipment");
                assertThat(call.arguments()).containsIgnoringCase("AA-1042");
            });
    }

}
