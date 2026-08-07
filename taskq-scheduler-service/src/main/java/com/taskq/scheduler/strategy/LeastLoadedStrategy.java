package com.taskq.scheduler.strategy;

import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Selects the worker with the lowest {@code currentLoad / maxConcurrency} ratio, so
 * heterogeneous-capacity workers are compared fairly rather than by raw running-container
 * count. Recommended production default — see docs/06-scheduling-algorithms.md.
 */
@Component
public class LeastLoadedStrategy implements SchedulingStrategy {

    @Override
    public Optional<WorkerSnapshot> selectWorker(SchedulableJob job, List<WorkerSnapshot> eligibleWorkers) {
        return eligibleWorkers.stream().min(Comparator.comparingDouble(WorkerSnapshot::loadRatio));
    }

    @Override
    public SchedulingStrategyType type() {
        return SchedulingStrategyType.LEAST_LOADED;
    }
}
