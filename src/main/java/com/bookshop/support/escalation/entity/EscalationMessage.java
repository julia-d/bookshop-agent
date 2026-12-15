package com.bookshop.support.escalation.entity;

import java.time.Instant;

import com.bookshop.support.transcript.Author;

/**
 * One message in a ticket's thread: a later customer message, or a staff reply.
 * @param author {@link Author#CUSTOMER} or {@link Author#STAFF}
 */
public record EscalationMessage(long id, long escalationId, Author author, String text, Instant createdAt) {
}
