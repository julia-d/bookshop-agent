package com.agent.acornatlas.support.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.agent.acornatlas.support.shop.validation.KnownCustomer;

/**
 * A customer message: {@code POST /api/chat/{sessionId}} (SPEC 6.8).
 */
public record ChatRequest(@NotNull @KnownCustomer String customerId, @NotBlank String text) {
}
