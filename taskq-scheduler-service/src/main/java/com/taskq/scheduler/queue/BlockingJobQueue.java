package com.taskq.scheduler.queue;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.concurrent.PriorityBlockingQueue;

/**
 * V1 {@link JobQueue} implementation, built on {@code PriorityBlockingQueue} rather than a
 * plain FIFO queue so Priority scheduling (docs/06-scheduling-algorithms.md) and delayed
 * retry re-enqueue (docs/05-sequence-flows.md, Retry Flow) both fall out of the same
 * underlying ordering: highest priority first, then earliest availableAt/insertion order.
 *
 * <p>Purely in-memory and disposable — on restart, {@code JobService} reloads every
 * QUEUED/RETRYING job from PostgreSQL and re-enqueues it (see docs/05-sequence-flows.md,
 * Scheduler Restart flow). This queue is a cache of "what's ready to schedule," never the
 * source of truth.
 */
@Component
public class BlockingJobQueue implements JobQueue {

    private static final Duration NOT_YET_DUE_PARK = Duration.ofMillis(50);

    private final PriorityBlockingQueue<QueuedJob> delegate = new PriorityBlockingQueue<>(
            64,
            Comparator.comparingInt(QueuedJob::priority).reversed()
                    .thenComparing(QueuedJob::availableAt)
    );

    @Override
    public void enqueue(QueuedJob job) {
        delegate.put(job);
    }

    @Override
    public void enqueueDelayed(QueuedJob job, Duration delay) {
        // Preserve lookupMisses — the dispatcher's bounded not-found retry depends on the
        // count surviving a re-queue.
        delegate.put(new QueuedJob(job.jobId(), job.priority(), Instant.now().plus(delay), job.lookupMisses()));
    }

    @Override
    public QueuedJob dequeue() throws InterruptedException {
        while (true) {
            QueuedJob head = delegate.take();
            if (!head.availableAt().isAfter(Instant.now())) {
                return head;
            }
            delegate.put(head);
            Thread.sleep(NOT_YET_DUE_PARK.toMillis());
        }
    }

    @Override
    public int size() {
        return delegate.size();
    }
}
