package com.agent.acornatlas.support.session;

import org.springframework.ai.agent.session.SessionFeature;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.ai.session.tool.SessionRecallTools;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.agent.acornatlas.support.AcornProperties;

/**
 * Hazel's memory of a chat (SPEC 6.4): the conversation kept per session in the JDBC
 * {@link SessionService}, compacted after each run, and searchable for recall.
 */
@Configuration(proxyBeanMethods = false)
class SessionMemoryConfiguration {

    /**
     * Enabled on the top-level agent only. {@link TurnCountTrigger} compacts when there are
     * <em>more</em> turns than its limit, so {@code compactionTurns - 1} compacts once that
     * many turns are reached. A plain window, no summarizer: a summary would cost another slow
     * model call, and {@code conversation_search} recalls what was dropped.
     */
    @Bean
    SessionFeature sessionFeature(SessionService sessionService, AcornProperties properties) {
        AcornProperties.Session session = properties.session();
        return new SessionFeature(sessionService, new TurnCountTrigger(session.compactionTurns() - 1),
                WindowCompactionStrategy.builder().lastTurns(session.keepLastTurns()).build());
    }

    @Bean
    SessionRecallTools sessionRecallTools(SessionService sessionService) {
        return SessionRecallTools.builder(sessionService).pageSize(5).build();
    }

}
