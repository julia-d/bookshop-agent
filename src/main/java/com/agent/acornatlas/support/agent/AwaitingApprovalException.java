package com.agent.acornatlas.support.agent;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * A message arrived while the chat waits for Sam's decision (SPEC 6.8): the chat is locked until
 * the paused run resumes and completes.
 */
@ResponseStatus(HttpStatus.CONFLICT)
public class AwaitingApprovalException extends RuntimeException {

    public AwaitingApprovalException(String sessionId) {
        super("Session " + sessionId + " is waiting for Sam's decision");
    }

}
