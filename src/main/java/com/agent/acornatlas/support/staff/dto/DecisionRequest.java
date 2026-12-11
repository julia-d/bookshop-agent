package com.agent.acornatlas.support.staff.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

/**
 * Sam's decision on an approval request.
 */
public record DecisionRequest(@NotNull Boolean approve, @Size(max = 1000) @Nullable String note) {
}
