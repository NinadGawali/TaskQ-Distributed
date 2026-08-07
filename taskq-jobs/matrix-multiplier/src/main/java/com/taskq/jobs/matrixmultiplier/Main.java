package com.taskq.jobs.matrixmultiplier;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Matrix Multiplication. Multiplies two randomly-generated NxN matrices using the naive
 * O(n^3) algorithm — CPU- and memory-bound, with {@code payload.size} as the scaling knob.
 *
 * <p>Simulated failure (~5%, per docs/09-docker-jobs.md): a size too large for the container's
 * memory allotment, surfacing as {@link OutOfMemoryError}. Caught explicitly so it exits 1
 * with a clear reason instead of dying on an uncaught error with an empty message.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.05;
    private static final int OOM_TRIGGER_SIZE = 20_000;

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        int size = JobEnv.intField(payload, "size", 220, 2, 40_000);

        JobEnv.log(correlationId, "Matrix Multiplication starting: size=" + size + "x" + size
                + " (" + ((long) size * size) + " cells per matrix)");

        try {
            // The worker caps container memory (--memory, see docs/09-docker-jobs.md), so an
            // oversized request is a real OOM rather than a simulated one.
            int effectiveSize = JobEnv.shouldFail(payload, FAILURE_RATE) ? OOM_TRIGGER_SIZE : size;
            if (effectiveSize != size) {
                JobEnv.log(correlationId, "Input size escalated to " + effectiveSize
                        + " — expected to exhaust the container memory limit");
            }

            double[][] a = randomMatrix(effectiveSize);
            double[][] b = randomMatrix(effectiveSize);
            double[][] result = new double[effectiveSize][effectiveSize];

            for (int i = 0; i < effectiveSize; i++) {
                for (int k = 0; k < effectiveSize; k++) {
                    double aik = a[i][k];
                    for (int j = 0; j < effectiveSize; j++) {
                        result[i][j] += aik * b[k][j];
                    }
                }
                if (effectiveSize >= 4 && i % (effectiveSize / 4) == 0 && i > 0) {
                    JobEnv.log(correlationId, "Computed " + i + "/" + effectiveSize + " rows");
                }
            }

            double checksum = 0;
            for (int i = 0; i < effectiveSize; i++) {
                checksum += result[i][i];
            }

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, String.format(
                    "Completed: %dx%d multiplication, trace checksum=%.4f, exiting 0",
                    effectiveSize, effectiveSize, checksum));
            System.exit(0);
        } catch (OutOfMemoryError e) {
            JobEnv.log(correlationId, "FAILED: out of memory multiplying " + size
                    + "x" + size + " matrices, exiting 1");
            System.exit(1);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static double[][] randomMatrix(int size) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double[][] matrix = new double[size][size];
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                matrix[i][j] = random.nextDouble();
            }
        }
        return matrix;
    }

    private Main() {
    }
}
