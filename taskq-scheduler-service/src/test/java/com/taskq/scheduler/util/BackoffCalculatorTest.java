package com.taskq.scheduler.util;

import com.taskq.common.enums.RetryPolicyType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffCalculatorTest {

    @Test
    void noneTypeAlwaysZero() {
        long delay = BackoffCalculator.computeDelayMs(RetryPolicyType.NONE, 3, 1000, 30000);
        assertThat(delay).isZero();
    }

    @Test
    void fixedDelayStaysWithinJitterBounds() {
        long delay = BackoffCalculator.computeDelayMs(RetryPolicyType.FIXED_DELAY, 5, 2000, 30000);
        assertThat(delay).isBetween(1600L, 2400L); // 2000 +/- 20%
    }

    @Test
    void exponentialBackoffDoublesPerAttempt() {
        // attempt 1: ~1000, attempt 2: ~2000, attempt 3: ~4000 (before hitting the cap)
        long attempt1 = BackoffCalculator.computeDelayMs(RetryPolicyType.EXPONENTIAL_BACKOFF, 1, 1000, 100_000);
        long attempt2 = BackoffCalculator.computeDelayMs(RetryPolicyType.EXPONENTIAL_BACKOFF, 2, 1000, 100_000);
        long attempt3 = BackoffCalculator.computeDelayMs(RetryPolicyType.EXPONENTIAL_BACKOFF, 3, 1000, 100_000);

        assertThat(attempt1).isBetween(800L, 1200L);
        assertThat(attempt2).isBetween(1600L, 2400L);
        assertThat(attempt3).isBetween(3200L, 4800L);
    }

    @Test
    void exponentialBackoffNeverExceedsMaxDelay() {
        long delay = BackoffCalculator.computeDelayMs(RetryPolicyType.EXPONENTIAL_BACKOFF, 20, 1000, 30_000);
        assertThat(delay).isLessThanOrEqualTo(Math.round(30_000 * 1.2));
    }

    @Test
    void neverGoesNegativeEvenAtHighAttemptCounts() {
        long delay = BackoffCalculator.computeDelayMs(RetryPolicyType.EXPONENTIAL_BACKOFF, 1000, 1000, 60_000);
        assertThat(delay).isPositive();
    }
}
