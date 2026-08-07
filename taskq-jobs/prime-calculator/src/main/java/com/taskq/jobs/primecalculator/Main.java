package com.taskq.jobs.primecalculator;

/**
 * Prime Number Calculator. Computes all primes up to {@code payload.limit} using trial
 * division rather than a bit-packed sieve — deliberately unoptimised so the job is genuinely
 * CPU-bound and useful for observing worker load under concurrency.
 *
 * <p>Simulated failure (~5%, per docs/09-docker-jobs.md): {@code limit} beyond a sanity bound,
 * guarding against pathological input. Exits 2 (not 1) to distinguish "bad input" from a
 * generic runtime failure.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.05;
    private static final int SANITY_LIMIT = 20_000_000;

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        int limit = JobEnv.intField(payload, "limit", 200_000, 10, Integer.MAX_VALUE);

        JobEnv.log(correlationId, "Prime Calculator starting: limit=" + limit);

        if (limit > SANITY_LIMIT) {
            JobEnv.log(correlationId, "FAILED: limit " + limit + " exceeds sanity bound "
                    + SANITY_LIMIT + ", exiting 2");
            System.exit(2);
        }

        try {
            if (JobEnv.shouldFail(payload, FAILURE_RATE)) {
                JobEnv.log(correlationId, "FAILED: computed limit rejected by sanity guard, exiting 2");
                System.exit(2);
            }

            int count = 0;
            int largest = 0;
            for (int candidate = 2; candidate <= limit; candidate++) {
                if (isPrime(candidate)) {
                    count++;
                    largest = candidate;
                }
                if (candidate % Math.max(1, limit / 4) == 0) {
                    JobEnv.log(correlationId, "Scanned up to " + candidate + "/" + limit
                            + " (" + count + " primes so far)");
                }
            }

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: found " + count + " primes below " + limit
                    + ", largest=" + largest + ", exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static boolean isPrime(int n) {
        if (n < 2) return false;
        if (n % 2 == 0) return n == 2;
        for (int divisor = 3; (long) divisor * divisor <= n; divisor += 2) {
            if (n % divisor == 0) return false;
        }
        return true;
    }

    private Main() {
    }
}
