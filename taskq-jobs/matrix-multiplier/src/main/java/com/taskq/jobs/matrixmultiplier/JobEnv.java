package com.taskq.jobs.matrixmultiplier;

import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small runtime helper shared by this job's entry point: reads the env vars the Worker
 * injects (JOB_ID / EXECUTION_ID / CORRELATION_ID / PAYLOAD_JSON), pulls typed fields out of
 * the payload, decides simulated failure, and paces execution into the documented duration
 * envelope.
 *
 * <p>Payload access is regex-based rather than using a JSON library: these jobs are
 * deliberately zero-dependency (docs/09-docker-jobs.md) and only ever read a handful of
 * flat scalar fields, so a full parser would be unnecessary weight in the image.
 *
 * <p>This class is duplicated verbatim in each job module by design — every job is an
 * independent repository with no shared platform dependency.
 */
final class JobEnv {

    static String get(String key, String fallback) {
        String value = System.getenv(key);
        return value != null && !value.isBlank() ? value : fallback;
    }

    static Integer rawInt(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    static int intField(String json, String field, int fallback, int min, int max) {
        Integer raw = rawInt(json, field);
        return raw == null ? fallback : Math.max(min, Math.min(max, raw));
    }

    static String stringField(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    static boolean boolField(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*(true|false)").matcher(json);
        return m.find() && Boolean.parseBoolean(m.group(1));
    }

    /**
     * Explicit {@code "simulateFailure": true} always fails and {@code false} always
     * succeeds - that determinism is what lets tests drive the retry flow on demand. Only
     * when the field is absent does the job fail at its own natural random rate.
     */
    static boolean shouldFail(String json, double naturalRate) {
        if (boolField(json, "simulateFailure")) {
            return true;
        }
        boolean explicitlyDisabled = Pattern.compile("\"simulateFailure\"\\s*:\\s*false").matcher(json).find();
        return !explicitlyDisabled && ThreadLocalRandom.current().nextDouble() < naturalRate;
    }

    /**
     * Holds the job open until it has run for at least {@code targetSeconds} (clamped to the
     * 5-20s envelope in docs/09-docker-jobs.md). The real work above still runs; this only
     * absorbs the difference so a job's duration is a property of the fixture rather than of
     * how fast the host happens to be - which is what makes these useful for exercising
     * scheduling, concurrency limits and timeouts predictably.
     */
    static void paceTo(long startMillis, String json) {
        int targetSeconds = intField(json, "durationSeconds", 5 + ThreadLocalRandom.current().nextInt(16), 5, 20);
        long remaining = (targetSeconds * 1000L) - (System.currentTimeMillis() - startMillis);
        if (remaining > 0) {
            try {
                Thread.sleep(remaining);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    static void log(String correlationId, String message) {
        System.out.println("[" + Instant.now() + "] [correlationId=" + correlationId + "] " + message);
    }

    private JobEnv() {
    }
}
