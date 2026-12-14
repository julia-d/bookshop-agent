package com.bookshop.support.chat.dto;

/**
 * One message in a {@link ChatResponseDto}.
 */
public record ChatMessageDto(String author, String text) {
}
