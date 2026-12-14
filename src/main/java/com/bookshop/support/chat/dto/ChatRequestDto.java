package com.bookshop.support.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.bookshop.support.shop.validation.KnownCustomer;

/**
 * A customer message: {@code POST /api/chat/{sessionId}} (SPEC 6.8).
 */
public record ChatRequestDto(@NotNull @KnownCustomer String customerId, @NotBlank String text) {
}
