package com.bookshop.support.transcript.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

import com.bookshop.support.transcript.Author;

/**
 * One line of the chat as the UI shows it. {@code metadata} holds extras for the
 * behind-the-scenes panel, like the support assistant's tool calls.
 */
public record TranscriptEntry(long id, Author author, String text, @Nullable JsonNode metadata, Instant createdAt) {
}
