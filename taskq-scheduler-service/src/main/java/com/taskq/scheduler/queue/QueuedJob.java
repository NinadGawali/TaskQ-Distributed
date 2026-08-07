package com.taskq.scheduler.queue;

import java.time.Instant;
import java.util.UUID;

/**
 * Lightweight handle sitting in the {@link JobQueue} — just enough to order and dequeue.
 * The full {@code Job} is reloaded from PostgreSQL by the dispatcher, which is what makes
 * this safe to keep purely in-memory (see docs/07-queue-design.md).
 *
 * <p>{@code lookupMisses} counts how many times the dispatcher dequeued this handle and could
 * not find the row. It exists so a job whose row is not yet visible (or a genuinely deleted
 * one) is retried a bounded number of times rather than either dropped instantly or requeued
 * forever.
 */
public record QueuedJob(UUID jobId, int priority, Instant availableAt, int lookupMisses) {

    public static QueuedJob readyNow(UUID jobId, int priority) {
        return new QueuedJob(jobId, priority, Instant.EPOCH, 0);
    }

    public QueuedJob withLookupMiss() {
        return new QueuedJob(jobId, priority, availableAt, lookupMisses + 1);
    }
}
