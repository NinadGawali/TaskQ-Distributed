package com.taskq.jobs.loganalyzer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Log Analyzer. Scans supplied ({@code payload.logContent}) or generated log lines for
 * {@code payload.pattern}, reporting match counts broken down by log level plus a sample of
 * matching lines.
 *
 * <p>Simulated failure (~8%, per docs/09-docker-jobs.md): an invalid regex pattern.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.08;
    private static final String[] LEVELS = {"INFO", "WARN", "ERROR", "DEBUG"};
    private static final String[] MESSAGES = {
            "connection reset by peer", "request completed", "cache miss",
            "timeout waiting for upstream", "retrying operation", "disk usage high"
    };

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        String patternText = JobEnv.stringField(payload, "pattern");
        patternText = patternText == null ? "timeout|reset|high" : patternText;
        int lineCount = JobEnv.intField(payload, "lineCount", 50_000, 1, 5_000_000);
        String logContent = JobEnv.stringField(payload, "logContent");

        JobEnv.log(correlationId, "Log Analyzer starting: pattern='" + patternText + "' "
                + (logContent != null ? "supplied log" : lineCount + " generated lines"));

        try {
            if (JobEnv.shouldFail(payload, FAILURE_RATE)) {
                patternText = "[unclosed(character|class";
                JobEnv.log(correlationId, "Using pattern '" + patternText + "'");
            }

            Pattern pattern;
            try {
                pattern = Pattern.compile(patternText);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("Invalid regex pattern '" + patternText
                        + "': " + e.getDescription());
            }

            String[] lines = logContent != null ? logContent.split("\\R") : generate(lineCount);

            Map<String, Integer> matchesByLevel = new LinkedHashMap<>();
            int totalMatches = 0;
            int samplesLogged = 0;
            for (String line : lines) {
                if (pattern.matcher(line).find()) {
                    totalMatches++;
                    matchesByLevel.merge(levelOf(line), 1, Integer::sum);
                    if (samplesLogged < 3) {
                        JobEnv.log(correlationId, "  match: " + line);
                        samplesLogged++;
                    }
                }
            }

            JobEnv.log(correlationId, "Scanned " + lines.length + " lines, " + totalMatches + " matched");
            matchesByLevel.forEach((level, count) ->
                    JobEnv.log(correlationId, String.format("  %-6s %d", level, count)));

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: " + totalMatches + " matches across "
                    + lines.length + " lines, exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static String levelOf(String line) {
        for (String level : LEVELS) {
            if (line.contains(level)) return level;
        }
        return "UNKNOWN";
    }

    private static String[] generate(int lineCount) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        String[] lines = new String[lineCount];
        for (int i = 0; i < lineCount; i++) {
            lines[i] = String.format("2026-08-06T10:%02d:%02d %s [thread-%d] %s",
                    random.nextInt(60), random.nextInt(60),
                    LEVELS[random.nextInt(LEVELS.length)], random.nextInt(8),
                    MESSAGES[random.nextInt(MESSAGES.length)]);
        }
        return lines;
    }

    private Main() {
    }
}
