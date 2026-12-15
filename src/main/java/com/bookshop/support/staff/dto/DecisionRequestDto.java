package com.bookshop.support.staff.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

/**
 * The staff decision on an approval request.
 */
public record DecisionRequestDto(@NotNull Boolean approve, @Size(max = 1000) @Nullable String note) {
}
