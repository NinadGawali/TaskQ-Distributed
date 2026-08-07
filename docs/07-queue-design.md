# Queue Abstraction Design

## Why This Gets Its Own Document

The spec's central constraint is: build on `BlockingQueue` now, but design so Kafka can replace it later *without changing business logic*. That's only achievable if every caller depends on a narrow interface, not on `java.util.concurrent.BlockingQueue` directly.

## Interface

```java
public interface JobQueue {
    void enqueue(QueuedJob job);
    void enqueueDelayed(QueuedJob job, Duration delay);   // for retry backoff
    QueuedJob dequeue() throws InterruptedException;       // blocks until a job is available
    int size();
}

public record QueuedJob(UUID jobId, int priority, Instant availableAt) {}
```

`SchedulerEngine`, `JobService`, and `RetryService` depend only on `JobQueue`. None of them import `java.util.concurrent.*` or any Kafka type.

## V1 Implementation: `BlockingJobQueue`

```java
@Component
public class BlockingJobQueue implements JobQueue {
    // PriorityBlockingQueue: orders by priority then availableAt, so Priority
    // scheduling (06-scheduling-algorithms.md) and delayed retry re-enqueue
    // both fall out of the same underlying structure.
    private final PriorityBlockingQueue<QueuedJob> delegate =
        new PriorityBlockingQueue<>(64, Comparator
            .comparingInt(QueuedJob::priority).reversed()
            .thenComparing(QueuedJob::availableAt));

    public void enqueue(QueuedJob job) { delegate.put(job); }

    public void enqueueDelayed(QueuedJob job, Duration delay) {
        delegate.put(new QueuedJob(job.jobId(), job.priority(), Instant.now().plus(delay)));
    }

    public QueuedJob dequeue() throws InterruptedException {
        while (true) {
            QueuedJob head = delegate.take();           // blocks if empty
            if (!head.availableAt().isAfter(Instant.now())) return head;
            delegate.put(head);                          // not yet due, requeue and yield
            Thread.sleep(50);                             // small backoff to avoid busy-spin
        }
    }

    public int size() { return delegate.size(); }
}
```

Using `PriorityBlockingQueue` rather than plain `LinkedBlockingQueue` gets priority ordering "for free" at the queue layer rather than needing `SchedulerEngine` to re-sort — matching the spec's literal instruction ("the queue should initially be implemented using Java's BlockingQueue") while satisfying the Priority strategy's ordering requirement described in [06-scheduling-algorithms.md](./06-scheduling-algorithms.md).

**Recovery**: on Scheduler startup, `JobService` reloads all `QUEUED`/`RETRYING` jobs from PostgreSQL and calls `enqueue()` for each — the queue is a disposable in-memory *cache* of "what's ready to be scheduled," not a source of truth (see [Scheduler Restart flow](./05-sequence-flows.md#5b-scheduler-restart)).

## Future Implementation: `KafkaJobQueue`

```java
@Component
@ConditionalOnProperty(name = "taskq.scheduler.queue.impl", havingValue = "kafka")
public class KafkaJobQueue implements JobQueue {
    private final KafkaTemplate<String, QueuedJob> producer;
    private final BlockingQueue<QueuedJob> localBuffer = new LinkedBlockingQueue<>(); // fed by a @KafkaListener

    public void enqueue(QueuedJob job) { producer.send("taskq.jobs.pending", job.jobId().toString(), job); }
    public void enqueueDelayed(QueuedJob job, Duration delay) { /* Kafka delay via scheduled produce or a delay topic */ }
    public QueuedJob dequeue() throws InterruptedException { return localBuffer.take(); } // @KafkaListener pushes into localBuffer
    public int size() { return localBuffer.size(); }
}
```

**What changes**: one new class + a Spring config property (`taskq.scheduler.queue.impl=kafka`) + a `spring-kafka` dependency + broker connection config.
**What does not change**: `SchedulerEngine`, `SchedulingStrategy` implementations, `WorkerRegistry`, `RetryService`, every controller, every repository, every test that mocks `JobQueue`. This is the concrete payoff of the interface boundary.

**Why not do this now (V1)**: Kafka adds an operational dependency (broker, topic management, consumer group rebalancing) with no benefit at the throughput this project targets (single scheduler, a handful of workers). `BlockingQueue` gives correct FIFO/priority semantics in-process with zero infrastructure — appropriate for V1's explicit goal of learning scheduling *before* messaging infrastructure. Kafka becomes worth it when: (a) multiple Scheduler instances need a shared queue (see leader-election note in [12-future-extensibility.md](./12-future-extensibility.md)), or (b) job submission rate needs durable buffering independent of PostgreSQL write throughput.

## Invariant: publish only after the transaction commits

The queue carries **job IDs, not job data** — the dispatcher reloads the row from PostgreSQL.
That makes *when* an ID becomes visible to the engine a correctness concern, not a detail.

`JobService.submitJob` and `RetryService.evaluate` are `@Transactional`. Enqueuing inside that
transaction publishes an ID whose row is not yet committed; the `scheduler-engine` thread reads
on its own connection and finds nothing. It loses that race in milliseconds:

```
15:48:50.841 [http-nio-8080-exec-8] Job 85141fba... submitted and queued
15:48:50.843 [scheduler-engine]     Dequeued job 85141fba... no longer exists, skipping
```

The job then sat in `QUEUED` **forever** — present in the database, absent from the queue,
recoverable only by a scheduler restart re-running the startup queue restore. Observably, the
dashboard showed `queued: 2` alongside `queueSize: 0`; that divergence is the signature.

Two rules follow, both now enforced in code:

1. **`JobQueuePublisher` defers every enqueue to after-commit** (via
   `TransactionSynchronization`), falling back to an immediate publish when no transaction is
   active (e.g. startup restore). No service calls `JobQueue` directly any more.
2. **A dequeued-but-missing job is retried, not dropped.** `JobDispatcher` requeues on a failed
   lookup up to `MAX_LOOKUP_MISSES` times before giving up, so a transient invisibility window
   can never permanently lose a job.

This is the same hazard as publishing to a message broker inside a database transaction, so
**a future `KafkaJobQueue` inherits it unchanged** — it must be fed through `JobQueuePublisher`
too. Rule 1 is what makes that safe without any change to the Kafka implementation itself.

## Bean Selection

```java
@Configuration
public class QueueConfig {
    @Bean
    @ConditionalOnProperty(name = "taskq.scheduler.queue.impl", havingValue = "in-memory", matchIfMissing = true)
    public JobQueue inMemoryJobQueue() { return new BlockingJobQueue(); }
}
```

Swapping implementations is a config change (`taskq.scheduler.queue.impl=kafka`), not a code change — consistent with the project's "configuration-driven design, no hardcoded values" principle.
