package com.bookshop.support.web.dto;

import org.jspecify.annotations.Nullable;

/**
 * One invalid input in a {@code validation-failed} problem: the field or parameter and why.
 */
public record FieldMessageDto(@Nullable String field, @Nullable String message) {
}
