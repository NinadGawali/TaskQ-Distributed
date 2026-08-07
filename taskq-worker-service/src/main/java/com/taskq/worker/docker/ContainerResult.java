package com.taskq.worker.docker;

import java.time.Instant;

/** Outcome of one {@code docker run} — pull/run/logs/rm — see docs/09-docker-jobs.md. */
public record ContainerResult(
        String containerId,
        int exitCode,
        String logs,
        Instant startedAt,
        Instant completedAt,
        boolean timedOut
) {
}
