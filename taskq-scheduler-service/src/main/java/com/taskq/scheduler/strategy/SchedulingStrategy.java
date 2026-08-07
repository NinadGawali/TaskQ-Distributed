package com.taskq.scheduler.strategy;

import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.scheduler.registry.WorkerSnapshot;

import java.util.List;
import java.util.Optional;

/**
 * Strategy pattern: pluggable worker-selection algorithms. See docs/06-scheduling-algorithms.md
 * for the full rationale of each implementation.
 *
 * <p><b>Contract:</b> {@code eligibleWorkers} is already filtered to ONLINE + has-capacity by
 * {@code WorkerRegistry.eligibleWorkers()} — implementations rank/select among candidates only,
 * they never re-check liveness or capacity themselves. Implementations MUST NOT perform I/O
 * (no repository calls, no HTTP) so they stay trivially unit-testable with plain fixtures.
 */
public interface SchedulingStrategy {

    Optional<WorkerSnapshot> selectWorker(SchedulableJob job, List<WorkerSnapshot> eligibleWorkers);

    SchedulingStrategyType type();
}
