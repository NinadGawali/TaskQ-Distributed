package com.taskq.common.dto.request;

import com.taskq.common.enums.RetryPolicyType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Retry policy attached to a job submission. {@code initialDelayMs} and {@code maxDelayMs}
 * are only meaningful for {@link RetryPolicyType#EXPONENTIAL_BACKOFF} /
 * {@link RetryPolicyType#FIXED_DELAY} — see docs/05-sequence-flows.md (Retry Flow).
 */
public record RetryPolicyRequest(
        @NotNull RetryPolicyType type,
        @Min(0) int maxRetries,
        @Min(0) long initialDelayMs,
        @Min(0) long maxDelayMs
) {
    public static RetryPolicyRequest none() {
        return new RetryPolicyRequest(RetryPolicyType.NONE, 0, 0, 0);
    }
}
