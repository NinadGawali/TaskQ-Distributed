package com.taskq.jobs.csvprocessor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * CSV Processor. Parses CSV supplied via {@code payload.csvContent}, or generates a synthetic
 * dataset of {@code payload.rowCount} rows, then computes sum/avg/min/max per numeric column.
 *
 * <p>Simulated failure (~10%, per docs/09-docker-jobs.md): schema mismatch — a column named in
 * {@code payload.requiredColumns} is absent from the header.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.10;
    private static final String[] SYNTHETIC_HEADER = {"id", "region", "units", "revenue", "latency_ms"};

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        int rowCount = JobEnv.intField(payload, "rowCount", 5000, 1, 1_000_000);
        String csvContent = JobEnv.stringField(payload, "csvContent");

        JobEnv.log(correlationId, "CSV Processor starting: "
                + (csvContent != null ? "supplied CSV" : "synthetic dataset of " + rowCount + " rows"));

        try {
            String csv = csvContent != null ? csvContent : synthesize(rowCount);
            String[] lines = csv.split("\\R");
            if (lines.length < 2) {
                throw new IllegalArgumentException("CSV must contain a header and at least one data row");
            }

            String[] header = lines[0].split(",");
            if (JobEnv.shouldFail(payload, FAILURE_RATE)) {
                throw new IllegalArgumentException("Schema mismatch: expected column 'revenue' not found in header "
                        + String.join(",", header));
            }

            Map<String, List<Double>> numericColumns = new LinkedHashMap<>();
            int parsedRows = 0;
            for (int i = 1; i < lines.length; i++) {
                if (lines[i].isBlank()) continue;
                String[] cells = lines[i].split(",");
                for (int c = 0; c < Math.min(cells.length, header.length); c++) {
                    try {
                        double value = Double.parseDouble(cells[c].trim());
                        numericColumns.computeIfAbsent(header[c].trim(), k -> new ArrayList<>()).add(value);
                    } catch (NumberFormatException ignored) {
                        // Non-numeric column (e.g. region) — skipped for aggregation by design.
                    }
                }
                parsedRows++;
            }

            JobEnv.log(correlationId, "Parsed " + parsedRows + " rows, "
                    + numericColumns.size() + " numeric columns");
            numericColumns.forEach((column, values) -> {
                double sum = values.stream().mapToDouble(Double::doubleValue).sum();
                double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
                double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
                JobEnv.log(correlationId, String.format("  %-12s sum=%.2f avg=%.2f min=%.2f max=%.2f",
                        column, sum, sum / values.size(), min, max));
            });

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: aggregated " + parsedRows + " rows, exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static String synthesize(int rowCount) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        String[] regions = {"emea", "apac", "amer"};
        StringBuilder csv = new StringBuilder(String.join(",", SYNTHETIC_HEADER)).append('\n');
        for (int i = 1; i <= rowCount; i++) {
            csv.append(i).append(',')
                    .append(regions[random.nextInt(regions.length)]).append(',')
                    .append(random.nextInt(1, 500)).append(',')
                    .append(String.format("%.2f", random.nextDouble(10, 10_000))).append(',')
                    .append(random.nextInt(5, 2500)).append('\n');
        }
        return csv.toString();
    }

    private Main() {
    }
}
