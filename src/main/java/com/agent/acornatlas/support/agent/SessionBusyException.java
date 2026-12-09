package com.agent.acornatlas.support.agent;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * A message arrived while Hazel is still answering the previous one in the same chat. The
 * {@code SessionFeature} allows one run per session at a time.
 */
@ResponseStatus(HttpStatus.CONFLICT)
public class SessionBusyException extends RuntimeException {

    public SessionBusyException(String sessionId) {
        super("Session " + sessionId + " is still answering the previous message");
    }

}
