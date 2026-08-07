package com.taskq.jobs.sleepsimulator;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sleep Simulator: sleeps {@code payload.durationSeconds} (clamped 5-20s, random within that
 * range if unset), then exits 0 — or exits 1 if {@code payload.simulateFailure} is true. Zero
 * external dependencies deliberately, so this is the job used to validate the Scheduler/Worker
 * pipeline before any of the other 9 jobs exist. See docs/09-docker-jobs.md.
 *
 * <p>Every job in the platform follows the same contract: read JOB_ID/EXECUTION_ID/
 * CORRELATION_ID + PAYLOAD_JSON from the environment (injected by the Worker's DockerExecutor),
 * do the work, log progress, and exit 0 (success) or non-zero (failure) — the ONLY signal the
 * Worker trusts.
 */
public final class Main {

    private static final Pattern DURATION_PATTERN = Pattern.compile("\"durationSeconds\"\\s*:\\s*(\\d+)");
    private static final Pattern FAILURE_PATTERN = Pattern.compile("\"simulateFailure\"\\s*:\\s*(true|false)");

    public static void main(String[] args) {
        String jobId = env("JOB_ID", "unknown");
        String executionId = env("EXECUTION_ID", "unknown");
        String correlationId = env("CORRELATION_ID", "unknown");
        String payloadJson = env("PAYLOAD_JSON", "");

        int durationSeconds = extractDuration(payloadJson);
        boolean simulateFailure = extractSimulateFailure(payloadJson);

        log(correlationId, "Sleep Simulator starting: jobId=" + jobId + " executionId=" + executionId
                + " durationSeconds=" + durationSeconds + " simulateFailure=" + simulateFailure);

        try {
            Thread.sleep(durationSeconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log(correlationId, "Interrupted mid-sleep, exiting 1");
            System.exit(1);
        }

        if (simulateFailure) {
            log(correlationId, "Completed sleep; simulateFailure=true, exiting 1");
            System.exit(1);
        }

        log(correlationId, "Completed sleep successfully, exiting 0");
        System.exit(0);
    }

    private static int extractDuration(String payloadJson) {
        Matcher matcher = DURATION_PATTERN.matcher(payloadJson);
        int requested = matcher.find() ? Integer.parseInt(matcher.group(1)) : (5 + (int) (Math.random() * 16));
        return Math.max(5, Math.min(20, requested));
    }

    private static boolean extractSimulateFailure(String payloadJson) {
        Matcher matcher = FAILURE_PATTERN.matcher(payloadJson);
        return matcher.find() && Boolean.parseBoolean(matcher.group(1));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value != null && !value.isBlank() ? value : fallback;
    }

    private static void log(String correlationId, String message) {
        System.out.println("[" + Instant.now() + "] [correlationId=" + correlationId + "] " + message);
    }

    private Main() {
    }
}
