package com.taskq.scheduler.queue;

import java.time.Duration;

/**
 * Narrow abstraction every caller (SchedulerEngine, JobService, RetryService) depends on
 * instead of {@code java.util.concurrent.BlockingQueue} directly. This is the seam that lets
 * a future {@code KafkaJobQueue} replace {@link BlockingJobQueue} with a config change and
 * zero business-logic changes — see docs/07-queue-design.md.
 */
public interface JobQueue {

    void enqueue(QueuedJob job);

    void enqueueDelayed(QueuedJob job, Duration delay);

    /** Blocks until a job is available and due. */
    QueuedJob dequeue() throws InterruptedException;

    int size();
}
