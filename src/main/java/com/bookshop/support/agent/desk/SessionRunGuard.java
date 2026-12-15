package com.bookshop.support.agent.desk;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import com.bookshop.support.agent.exception.SessionBusyException;

/**
 * One run at a time per chat session. This guard is what keeps the support assistant's memory
 * consistent: {@code SessionFeature} appends only the messages past what the session already holds,
 * so two runs on the same session at once make the later one's turn vanish silently, with no error.
 * Every entry point into a run on a session (a customer message, and from Phase 3 a resume after
 * the staff decision) must hold the guard. In memory only: it doesn't survive a restart.
 */
@Component
public class SessionRunGuard {

    private final Set<String> running = ConcurrentHashMap.newKeySet();

    /**
     * @throws SessionBusyException if a run on the session is in progress
     */
    public void acquire(String sessionId) {
        if (!running.add(sessionId)) {
            throw new SessionBusyException(sessionId);
        }
    }

    public void release(String sessionId) {
        running.remove(sessionId);
    }

}
