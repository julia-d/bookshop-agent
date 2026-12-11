package com.agent.acornatlas.support.staff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

/**
 * Sam's reply to an escalated chat. A blank voucher code means no voucher.
 */
public record ReplyRequest(@NotBlank @Size(max = 2000) String text,
        @Pattern(regexp = "\\s*([A-Za-z0-9-]{1,32}\\s*)?",
                message = "letters, digits and '-', at most 32") @Nullable String voucherCode) {
}
