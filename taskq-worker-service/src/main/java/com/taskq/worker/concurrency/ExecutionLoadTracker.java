package com.taskq.worker.concurrency;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared active-execution counter read by both {@code ExecutionService} (capacity check on
 * accept — the worker's own last line of defense against over-dispatch, belt-and-suspenders
 * alongside the Scheduler's WorkerRegistry filtering, see docs/04-api-contracts.md) and
 * {@code HeartbeatPublisher} (reports currentLoad/availableCapacity every 5s).
 */
@Component
public class ExecutionLoadTracker {

    private final AtomicInteger activeExecutions = new AtomicInteger(0);

    /** Atomically increments only if doing so would not exceed {@code maxConcurrency}. */
    public boolean tryAcquire(int maxConcurrency) {
        int current;
        do {
            current = activeExecutions.get();
            if (current >= maxConcurrency) {
                return false;
            }
        } while (!activeExecutions.compareAndSet(current, current + 1));
        return true;
    }

    public void release() {
        activeExecutions.updateAndGet(current -> Math.max(0, current - 1));
    }

    public int current() {
        return activeExecutions.get();
    }
}
