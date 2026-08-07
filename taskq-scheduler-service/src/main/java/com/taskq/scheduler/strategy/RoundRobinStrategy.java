package com.taskq.scheduler.strategy;

import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Rotates through eligible workers via a shared cursor. Fairness is approximate — the
 * eligible-worker list composition changes tick-to-tick as workers go on/offline, so the
 * cursor is only guaranteed to advance, not to guarantee each worker gets an exactly equal
 * share under churn. See docs/06-scheduling-algorithms.md for why this tradeoff is accepted
 * in V1 (LeastLoaded is the strategy that actually load-balances under heterogeneity).
 */
@Component
public class RoundRobinStrategy implements SchedulingStrategy {

    private final AtomicInteger cursor = new AtomicInteger(0);

    @Override
    public Optional<WorkerSnapshot> selectWorker(SchedulableJob job, List<WorkerSnapshot> eligibleWorkers) {
        if (eligibleWorkers.isEmpty()) {
            return Optional.empty();
        }
        int index = Math.floorMod(cursor.getAndIncrement(), eligibleWorkers.size());
        return Optional.of(eligibleWorkers.get(index));
    }

    @Override
    public SchedulingStrategyType type() {
        return SchedulingStrategyType.ROUND_ROBIN;
    }
}
