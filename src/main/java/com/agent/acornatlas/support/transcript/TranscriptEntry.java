package com.agent.acornatlas.support.transcript;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * One line of the chat as the UI shows it. {@code metadata} holds extras for the
 * behind-the-scenes panel, like Hazel's tool calls.
 */
public record TranscriptEntry(long id, Author author, String text, @Nullable JsonNode metadata, Instant createdAt) {
}
