package com.taskq.scheduler.strategy;

import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Not a worker-selection heuristic in its own right — priority ordering is handled by the
 * queue ({@code BlockingJobQueue}'s {@code PriorityBlockingQueue}), which determines WHICH
 * job is dequeued next. This strategy answers WHICH worker gets that dequeued job, by
 * delegating to {@link LeastLoadedStrategy}. Kept as a distinct {@code SchedulingStrategyType}
 * for API/config clarity — see docs/06-scheduling-algorithms.md ("Priority Scheduling") for
 * why the two concerns are deliberately not conflated into one strategy.
 */
@Component
public class PriorityStrategy implements SchedulingStrategy {

    private final LeastLoadedStrategy delegate;

    public PriorityStrategy(LeastLoadedStrategy delegate) {
        this.delegate = delegate;
    }

    @Override
    public Optional<WorkerSnapshot> selectWorker(SchedulableJob job, List<WorkerSnapshot> eligibleWorkers) {
        return delegate.selectWorker(job, eligibleWorkers);
    }

    @Override
    public SchedulingStrategyType type() {
        return SchedulingStrategyType.PRIORITY;
    }
}
