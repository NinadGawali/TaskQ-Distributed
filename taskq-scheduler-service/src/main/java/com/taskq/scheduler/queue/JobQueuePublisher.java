package com.taskq.scheduler.queue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;

/**
 * Publishes jobs onto the {@link JobQueue} <b>only once the surrounding database transaction
 * has committed</b>.
 *
 * <p>Why this exists: the queue carries job IDs, not job data. If an ID is published while the
 * INSERT is still uncommitted, the scheduler-engine thread — which reads on its own connection
 * — can dequeue that ID and find no such row. Enqueue-then-commit is a race the engine loses
 * within milliseconds:
 *
 * <pre>
 *   15:48:50.841 [http-nio-8080-exec-8] Job 85141fba... submitted and queued
 *   15:48:50.843 [scheduler-engine]     Dequeued job 85141fba... no longer exists, skipping
 * </pre>
 *
 * The job then sat in QUEUED forever, because the dispatcher had already discarded it. This is
 * the same hazard as publishing to a message broker inside a transaction, and the same fix:
 * defer the publish to after-commit.
 *
 * <p>When there is no active transaction (e.g. startup queue restore), publishing happens
 * immediately — there is nothing to wait for.
 */
@Component
public class JobQueuePublisher {

    private static final Logger log = LoggerFactory.getLogger(JobQueuePublisher.class);

    private final JobQueue jobQueue;

    public JobQueuePublisher(JobQueue jobQueue) {
        this.jobQueue = jobQueue;
    }

    public void publish(QueuedJob job) {
        afterCommit(() -> jobQueue.enqueue(job), job);
    }

    public void publishDelayed(QueuedJob job, Duration delay) {
        afterCommit(() -> jobQueue.enqueueDelayed(job, delay), job);
    }

    private void afterCommit(Runnable action, QueuedJob job) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }

            @Override
            public void afterCompletion(int status) {
                // A rolled-back submission must not leave a phantom ID on the queue pointing at
                // a row that will never exist.
                if (status != STATUS_COMMITTED) {
                    log.warn("Transaction did not commit (status={}); job {} was not enqueued",
                            status, job.jobId());
                }
            }
        });
    }
}
