package com.agent.acornatlas.support.escalation.entity;

import java.time.Instant;

import com.agent.acornatlas.support.transcript.Author;

/**
 * One message in a ticket's thread: a later customer message, or Sam's reply.
 * @param author {@link Author#CUSTOMER} or {@link Author#STAFF}
 */
public record EscalationMessage(long id, long escalationId, Author author, String text, Instant createdAt) {
}
