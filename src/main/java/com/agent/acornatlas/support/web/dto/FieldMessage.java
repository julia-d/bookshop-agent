package com.agent.acornatlas.support.web.dto;

import org.jspecify.annotations.Nullable;

/**
 * One invalid input in a {@code validation-failed} problem: the field or parameter and why.
 */
public record FieldMessage(@Nullable String field, @Nullable String message) {
}
