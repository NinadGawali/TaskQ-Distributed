package com.taskq.scheduler.queue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for the submit-then-vanish race.
 *
 * <p>The bug: {@code JobService.submitJob} is {@code @Transactional} and enqueued the job ID
 * before the INSERT committed. The scheduler-engine thread dequeued that ID within
 * milliseconds, looked it up on its own connection, found nothing, and discarded it — leaving
 * the job stuck in QUEUED forever with an empty queue:
 *
 * <pre>
 *   15:48:50.841 Job 85141fba... submitted and queued
 *   15:48:50.843 Dequeued job 85141fba... no longer exists, skipping
 * </pre>
 */
class JobQueuePublisherTest {

    private final BlockingJobQueue queue = new BlockingJobQueue();
    private final JobQueuePublisher publisher = new JobQueuePublisher(queue);

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void publishesImmediatelyWhenNoTransactionIsActive() {
        publisher.publish(QueuedJob.readyNow(UUID.randomUUID(), 1));

        assertThat(queue.size()).isEqualTo(1);
    }

    @Test
    void doesNotPublishUntilTheTransactionCommits() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.publish(QueuedJob.readyNow(UUID.randomUUID(), 1));

        // This is the whole point: while the transaction is open the job must NOT be visible
        // to the engine, because the row it refers to is not committed yet.
        assertThat(queue.size()).isZero();

        commit();

        assertThat(queue.size()).isEqualTo(1);
    }

    @Test
    void delayedPublishAlsoWaitsForCommit() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishDelayed(QueuedJob.readyNow(UUID.randomUUID(), 1), Duration.ofMillis(10));
        assertThat(queue.size()).isZero();

        commit();

        assertThat(queue.size()).isEqualTo(1);
    }

    @Test
    void rolledBackTransactionNeverEnqueuesThePhantomJob() {
        TransactionSynchronizationManager.initSynchronization();

        publisher.publish(QueuedJob.readyNow(UUID.randomUUID(), 1));
        // Rollback: afterCompletion fires without afterCommit, so nothing is published.
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK));
        TransactionSynchronizationManager.clearSynchronization();

        assertThat(queue.size()).isZero();
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> {
            sync.beforeCommit(false);
            sync.afterCommit();
            sync.afterCompletion(org.springframework.transaction.support.TransactionSynchronization.STATUS_COMMITTED);
        });
        TransactionSynchronizationManager.clearSynchronization();
    }
}
