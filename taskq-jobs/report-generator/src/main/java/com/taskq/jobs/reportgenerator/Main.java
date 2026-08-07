package com.taskq.jobs.reportgenerator;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Report Generator. Aggregates mock metrics into a formatted fixed-width text report with
 * per-region rollups and a summary footer.
 *
 * <p>Simulated failure (~7%, per docs/09-docker-jobs.md): a required payload field
 * ({@code reportTitle}) is missing.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.07;
    private static final String[] REGIONS = {"EMEA", "APAC", "AMER", "LATAM"};

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        String reportTitle = JobEnv.stringField(payload, "reportTitle");
        int recordCount = JobEnv.intField(payload, "recordCount", 20_000, 1, 5_000_000);

        JobEnv.log(correlationId, "Report Generator starting: recordCount=" + recordCount
                + " title=" + (reportTitle == null ? "<missing>" : reportTitle));

        try {
            if (JobEnv.shouldFail(payload, FAILURE_RATE) || reportTitle == null) {
                if (reportTitle == null) {
                    throw new IllegalArgumentException("Required payload field 'reportTitle' is missing");
                }
                throw new IllegalArgumentException("Required payload field 'reportPeriod' is missing");
            }

            ThreadLocalRandom random = ThreadLocalRandom.current();
            Map<String, long[]> byRegion = new LinkedHashMap<>();  // region -> [orders, revenueCents]
            for (String region : REGIONS) {
                byRegion.put(region, new long[]{0, 0});
            }

            for (int i = 0; i < recordCount; i++) {
                long[] bucket = byRegion.get(REGIONS[random.nextInt(REGIONS.length)]);
                bucket[0]++;
                bucket[1] += random.nextLong(500, 250_000);
            }

            StringBuilder report = new StringBuilder();
            report.append('\n').append("=".repeat(64)).append('\n')
                    .append(center(reportTitle, 64)).append('\n')
                    .append("=".repeat(64)).append('\n')
                    .append(String.format("%-10s %12s %16s %14s%n", "REGION", "ORDERS", "REVENUE", "AVG ORDER"))
                    .append("-".repeat(64)).append('\n');

            long totalOrders = 0;
            long totalRevenue = 0;
            for (Map.Entry<String, long[]> entry : byRegion.entrySet()) {
                long orders = entry.getValue()[0];
                long revenue = entry.getValue()[1];
                totalOrders += orders;
                totalRevenue += revenue;
                report.append(String.format("%-10s %12d %16s %14s%n", entry.getKey(), orders,
                        money(revenue), orders == 0 ? "-" : money(revenue / orders)));
            }

            report.append("-".repeat(64)).append('\n')
                    .append(String.format("%-10s %12d %16s %14s%n", "TOTAL", totalOrders,
                            money(totalRevenue), totalOrders == 0 ? "-" : money(totalRevenue / totalOrders)))
                    .append("=".repeat(64));

            System.out.println(report);

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: report generated over " + recordCount
                    + " records, exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static String money(long cents) {
        return String.format("$%,.2f", cents / 100.0);
    }

    private static String center(String text, int width) {
        if (text.length() >= width) return text;
        int left = (width - text.length()) / 2;
        return " ".repeat(left) + text;
    }

    private Main() {
    }
}
