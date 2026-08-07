package com.taskq.jobs.jsonvalidator;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON Validator. Checks a JSON document's structural well-formedness (balanced braces,
 * brackets and quotes) and the presence of {@code payload.requiredFields}, reporting every
 * violation found rather than stopping at the first.
 *
 * <p>Failure rate is intentionally the highest of the ten jobs (~15%, per
 * docs/09-docker-jobs.md) because failing on invalid input IS this job's purpose — it is the
 * fixture that most often exercises the retry path.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.15;

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        String document = JobEnv.stringField(payload, "jsonDocument");
        String requiredFields = JobEnv.stringField(payload, "requiredFields");
        int iterations = JobEnv.intField(payload, "iterations", 2000, 1, 1_000_000);

        JobEnv.log(correlationId, "JSON Validator starting: "
                + (document != null ? "supplied document" : "synthetic document")
                + " iterations=" + iterations);

        try {
            boolean injectInvalid = JobEnv.shouldFail(payload, FAILURE_RATE);
            String target = document != null ? document : synthesize(injectInvalid);

            List<String> violations = new ArrayList<>();
            for (int i = 0; i < iterations; i++) {
                violations = validate(target, requiredFields);
            }

            if (!violations.isEmpty()) {
                JobEnv.log(correlationId, "Validation FAILED with " + violations.size() + " violation(s):");
                violations.forEach(v -> JobEnv.log(correlationId, "  - " + v));
                JobEnv.log(correlationId, "exiting 1");
                System.exit(1);
            }

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: document valid after " + iterations
                    + " validation passes, exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static List<String> validate(String json, String requiredFields) {
        List<String> violations = new ArrayList<>();

        int braces = 0;
        int brackets = 0;
        boolean inString = false;
        boolean escaped = false;
        for (char c : json.toCharArray()) {
            if (escaped) {
                escaped = false;
                continue;
            }
            if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                inString = !inString;
            } else if (!inString) {
                switch (c) {
                    case '{' -> braces++;
                    case '}' -> braces--;
                    case '[' -> brackets++;
                    case ']' -> brackets--;
                    default -> { }
                }
            }
            if (braces < 0) {
                violations.add("unbalanced '}' before matching '{'");
                break;
            }
            if (brackets < 0) {
                violations.add("unbalanced ']' before matching '['");
                break;
            }
        }
        if (inString) violations.add("unterminated string literal");
        if (braces > 0) violations.add(braces + " unclosed '{'");
        if (brackets > 0) violations.add(brackets + " unclosed '['");

        if (requiredFields != null && !requiredFields.isBlank()) {
            for (String field : requiredFields.split(",")) {
                String trimmed = field.trim();
                if (!trimmed.isEmpty() && !json.contains("\"" + trimmed + "\"")) {
                    violations.add("required field '" + trimmed + "' is missing");
                }
            }
        }
        return violations;
    }

    private static String synthesize(boolean invalid) {
        String valid = "{\"orderId\":\"A-1001\",\"items\":[{\"sku\":\"X1\",\"qty\":2}],\"total\":49.90}";
        return invalid ? valid.substring(0, valid.length() - 1) : valid; // drop the closing brace
    }

    private Main() {
    }
}
