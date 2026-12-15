package com.bookshop.support.agent.exception;

/**
 * A message arrived while the support assistant is still answering the previous one in the same
 * chat. The {@code SessionFeature} allows one run per session at a time.
 */
public class SessionBusyException extends RuntimeException {

    public SessionBusyException(String sessionId) {
        super("Session " + sessionId + " is still answering the previous message");
    }

}
