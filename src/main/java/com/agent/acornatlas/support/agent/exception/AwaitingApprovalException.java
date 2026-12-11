package com.agent.acornatlas.support.agent.exception;

/**
 * A message arrived while the chat waits for Sam's decision (SPEC 6.8): the chat is locked until
 * the paused run resumes and completes.
 */
public class AwaitingApprovalException extends RuntimeException {

    public AwaitingApprovalException(String sessionId) {
        super("Session " + sessionId + " is waiting for Sam's decision");
    }

}
