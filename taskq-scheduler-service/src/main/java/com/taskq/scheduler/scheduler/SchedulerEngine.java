package com.taskq.scheduler.scheduler;

import com.taskq.scheduler.queue.JobQueue;
import com.taskq.scheduler.queue.QueuedJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The scheduling engine's dispatch loop: {@code queue.dequeue()} (blocks) -> hand off to
 * {@link JobDispatcher}, forever. Runs on one dedicated daemon thread — V1 has exactly one
 * Scheduler instance and one dispatch thread, which is what makes dispatch-time invariants
 * (no double-dispatch of the same job) hold without extra locking. See
 * docs/01-high-level-design.md and docs/12-future-extensibility.md (Leader Election) for what
 * changes when this becomes multi-instance.
 *
 * <p>Implemented as a {@link SmartLifecycle} rather than {@code @Scheduled} because the loop
 * body blocks on {@code JobQueue.dequeue()} — a fixed-delay scheduled method would either
 * tie up a pool thread indefinitely or require awkward timeout polling.
 */
@Component
public class SchedulerEngine implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SchedulerEngine.class);

    private final JobQueue jobQueue;
    private final JobDispatcher dispatcher;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "scheduler-engine");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean running = false;

    public SchedulerEngine(JobQueue jobQueue, JobDispatcher dispatcher) {
        this.jobQueue = jobQueue;
        this.dispatcher = dispatcher;
    }

    @Override
    public void start() {
        running = true;
        executor.submit(this::loop);
        log.info("SchedulerEngine started");
    }

    private void loop() {
        try {
            while (running) {
                try {
                    QueuedJob queuedJob = jobQueue.dequeue();
                    dispatcher.dispatch(queuedJob);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Throwable t) {
                    // Catch Throwable, not Exception: an Error (OutOfMemoryError,
                    // NoClassDefFoundError, ...) escaping here would end the loop and stall
                    // EVERY job indefinitely with no log line — the scheduler would look
                    // healthy (process up, heartbeats fine, API responsive) while silently
                    // dispatching nothing. A single bad dispatch must never kill the loop.
                    log.error("Unhandled error in scheduler engine loop, continuing", t);
                }
            }
        } finally {
            // Reached only on shutdown or a genuinely unrecoverable exit. Logged loudly
            // because a dead dispatch loop is invisible from the outside.
            if (running) {
                log.error("SchedulerEngine loop exited while still marked running — no jobs will be dispatched");
            } else {
                log.info("SchedulerEngine loop exited cleanly");
            }
        }
    }

    @Override
    public void stop() {
        running = false;
        executor.shutdownNow();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        log.info("SchedulerEngine stopped");
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 1;
    }
}
