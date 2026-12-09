package com.agent.acornatlas.support.session;

import java.util.Set;

import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.EventType;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.stereotype.Component;

/**
 * Reads the session log for the behind-the-scenes panel. Read-only.
 */
@Component
public class SessionMemoryInspector {

    private static final EventFilter COMPACTIONS = EventFilter.builder()
        .eventTypes(Set.of(EventType.COMPACTION))
        .build();

    private final SessionService sessionService;

    public SessionMemoryInspector(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    public SessionMemoryStats stats(String sessionId) {
        if (sessionService.findById(sessionId) == null) {
            return SessionMemoryStats.EMPTY;
        }
        return new SessionMemoryStats(sessionService.getEvents(sessionId).size(),
                sessionService.getEvents(sessionId, COMPACTIONS).stream().map(SessionEvent::getTimestamp).toList());
    }

}
