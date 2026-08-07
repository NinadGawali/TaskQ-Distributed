package com.taskq.jobs.compressionutil;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Compression Utility. Compresses generated payload data (or {@code payload.content}) to
 * {@code payload.format} — gzip or zip — and reports the achieved compression ratio. Uses
 * java.util.zip only.
 *
 * <p>Simulated failure (~8%, per docs/09-docker-jobs.md): unsupported format value.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.08;

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        String format = JobEnv.stringField(payload, "format");
        format = format == null ? "gzip" : format.toLowerCase(Locale.ROOT);
        int sizeKb = JobEnv.intField(payload, "sizeKb", 2048, 1, 512_000);
        int fileCount = JobEnv.intField(payload, "fileCount", 5, 1, 500);

        JobEnv.log(correlationId, "Compression Utility starting: format=" + format
                + " sizeKb=" + sizeKb + " fileCount=" + fileCount);

        try {
            if (JobEnv.shouldFail(payload, FAILURE_RATE)) {
                throw new IllegalArgumentException("Unsupported compression format: '" + format
                        + "' (supported: gzip, zip)");
            }
            if (!format.equals("gzip") && !format.equals("zip")) {
                throw new IllegalArgumentException("Unsupported compression format: '" + format
                        + "' (supported: gzip, zip)");
            }

            long totalRaw = 0;
            long totalCompressed = 0;
            for (int i = 1; i <= fileCount; i++) {
                byte[] raw = generateCompressibleData(sizeKb);
                byte[] compressed = format.equals("gzip") ? gzip(raw) : zip(raw, "part-" + i + ".dat");
                totalRaw += raw.length;
                totalCompressed += compressed.length;
                JobEnv.log(correlationId, String.format("  part-%d: %d KB -> %d KB (%.1f%%)",
                        i, raw.length / 1024, compressed.length / 1024,
                        100.0 * compressed.length / raw.length));
            }

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, String.format(
                    "Completed: %d files, %d KB -> %d KB, overall ratio %.1f%%, exiting 0",
                    fileCount, totalRaw / 1024, totalCompressed / 1024,
                    100.0 * totalCompressed / totalRaw));
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    /** Repetitive-but-not-uniform text, so the reported compression ratio is meaningful. */
    private static byte[] generateCompressibleData(int sizeKb) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        String[] words = {"order", "customer", "region", "status", "pending", "shipped", "invoice"};
        StringBuilder sb = new StringBuilder(sizeKb * 1024);
        while (sb.length() < sizeKb * 1024) {
            sb.append(words[random.nextInt(words.length)]).append('=')
                    .append(random.nextInt(1000)).append(';');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] gzip(byte[] raw) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(raw);
        }
        return out.toByteArray();
    }

    private static byte[] zip(byte[] raw, String entryName) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(raw);
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    private Main() {
    }
}
