package com.agent.acornatlas.support.transcript.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

import com.agent.acornatlas.support.transcript.Author;

/**
 * One line of the chat as the UI shows it. {@code metadata} holds extras for the
 * behind-the-scenes panel, like Hazel's tool calls.
 */
public record TranscriptEntry(long id, Author author, String text, @Nullable JsonNode metadata, Instant createdAt) {
}
