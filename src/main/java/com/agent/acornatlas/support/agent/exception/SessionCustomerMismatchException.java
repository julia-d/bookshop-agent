package com.agent.acornatlas.support.agent.exception;

/**
 * A message names a different customer than the one the chat session belongs to.
 */
public class SessionCustomerMismatchException extends RuntimeException {

    public SessionCustomerMismatchException(String sessionId) {
        super("Session " + sessionId + " belongs to another customer");
    }

}
