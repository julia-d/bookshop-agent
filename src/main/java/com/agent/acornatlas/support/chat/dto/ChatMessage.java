package com.agent.acornatlas.support.chat.dto;

/**
 * One message in a {@link ChatResponse}.
 */
public record ChatMessage(String author, String text) {
}
