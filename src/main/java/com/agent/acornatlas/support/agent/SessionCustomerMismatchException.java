package com.agent.acornatlas.support.agent;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * A message names a different customer than the one the chat session belongs to.
 */
@ResponseStatus(HttpStatus.CONFLICT)
public class SessionCustomerMismatchException extends RuntimeException {

    public SessionCustomerMismatchException(String sessionId) {
        super("Session " + sessionId + " belongs to another customer");
    }

}
