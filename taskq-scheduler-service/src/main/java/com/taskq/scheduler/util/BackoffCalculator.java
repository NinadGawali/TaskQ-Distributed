package com.taskq.scheduler.util;

import com.taskq.common.enums.RetryPolicyType;

import java.util.concurrent.ThreadLocalRandom;

/**
 * {@code delay = min(initialDelayMs * 2^(attempt-1), maxDelayMs) +/- 20% jitter}. Jitter
 * prevents synchronized retry storms across many jobs that failed at the same time (e.g.
 * during a brief worker outage) — see docs/05-sequence-flows.md (Retry Flow).
 */
public final class BackoffCalculator {

    private static final double JITTER_SPREAD = 0.2;

    private BackoffCalculator() {
    }

    public static long computeDelayMs(RetryPolicyType type, int attemptNumber, long initialDelayMs, long maxDelayMs) {
        long base = switch (type) {
            case NONE -> 0L;
            case FIXED_DELAY -> initialDelayMs;
            case EXPONENTIAL_BACKOFF -> exponential(attemptNumber, initialDelayMs, maxDelayMs);
        };
        if (base <= 0) {
            return 0L;
        }
        double jitterFactor = (1 - JITTER_SPREAD) + ThreadLocalRandom.current().nextDouble() * (2 * JITTER_SPREAD);
        return Math.round(base * jitterFactor);
    }

    private static long exponential(int attemptNumber, long initialDelayMs, long maxDelayMs) {
        long cap = maxDelayMs > 0 ? maxDelayMs : Long.MAX_VALUE;
        long delay = Math.min(initialDelayMs, cap);
        int doublings = Math.max(attemptNumber - 1, 0);
        // Saturating doubling loop rather than initialDelayMs * 2^doublings: for large
        // attempt counts that shift-and-multiply silently overflows/wraps in a long (can
        // even land back on a small positive value), so we clamp to the cap on every step
        // instead of computing the huge uncapped value at all.
        for (int i = 0; i < doublings && delay < cap; i++) {
            delay = (delay > cap - delay) ? cap : delay * 2;
        }
        return delay;
    }
}
