package com.agent.acornatlas.support.testing;

import static org.mockito.Mockito.mock;

import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Model and checkpoint doubles so that offline tests never reach Ollama: a
 * {@link ScriptedChatModel} for the chat model, a Mockito mock for the decision model, and an
 * {@link InMemoryCheckpointStore}. Tests script them by injecting the beans.
 */
@TestConfiguration(proxyBeanMethods = false)
public class OfflineTestConfiguration {

    @Bean
    @Primary
    ScriptedChatModel scriptedChatModel() {
        return new ScriptedChatModel();
    }

    @Bean
    @Primary
    DecisionModel mockDecisionModel() {
        return mock(DecisionModel.class);
    }

    @Bean
    @Primary
    CheckpointStore inMemoryCheckpointStore() {
        return new InMemoryCheckpointStore();
    }

}
