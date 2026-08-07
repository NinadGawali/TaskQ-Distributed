package com.taskq.scheduler.strategy;

import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Picks the first eligible worker in registry iteration (registration) order. O(1), zero
 * fairness guarantees — the baseline other strategies are compared against. See
 * docs/06-scheduling-algorithms.md.
 */
@Component
public class FirstAvailableStrategy implements SchedulingStrategy {

    @Override
    public Optional<WorkerSnapshot> selectWorker(SchedulableJob job, List<WorkerSnapshot> eligibleWorkers) {
        return eligibleWorkers.isEmpty() ? Optional.empty() : Optional.of(eligibleWorkers.get(0));
    }

    @Override
    public SchedulingStrategyType type() {
        return SchedulingStrategyType.FIRST_AVAILABLE;
    }
}
