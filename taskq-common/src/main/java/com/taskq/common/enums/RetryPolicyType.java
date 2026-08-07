package com.taskq.common.enums;

/** How a failed job's next retry delay is computed. See docs/05-sequence-flows.md (Retry Flow). */
public enum RetryPolicyType {
    NONE,
    FIXED_DELAY,
    EXPONENTIAL_BACKOFF
}
