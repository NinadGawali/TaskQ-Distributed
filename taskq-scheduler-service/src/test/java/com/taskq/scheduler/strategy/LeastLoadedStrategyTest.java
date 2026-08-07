package com.taskq.scheduler.strategy;

import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LeastLoadedStrategyTest {

    private final LeastLoadedStrategy strategy = new LeastLoadedStrategy();

    private WorkerSnapshot worker(int maxConcurrency, int currentLoad) {
        return WorkerSnapshot.builder()
                .workerId(UUID.randomUUID())
                .host("localhost").port(8081)
                .status(WorkerStatus.ONLINE)
                .maxConcurrency(maxConcurrency)
                .currentLoad(currentLoad)
                .build();
    }

    @Test
    void returnsEmptyWhenNoWorkers() {
        Optional<WorkerSnapshot> result = strategy.selectWorker(new SchedulableJob(UUID.randomUUID(), 0), List.of());
        assertThat(result).isEmpty();
    }

    @Test
    void picksLowestNormalizedLoadNotRawCount() {
        // worker A: 3/4 = 0.75 load, worker B: 8/10 = 0.8 load -> A should win despite fewer max slots
        WorkerSnapshot a = worker(4, 3);
        WorkerSnapshot b = worker(10, 8);

        Optional<WorkerSnapshot> result = strategy.selectWorker(new SchedulableJob(UUID.randomUUID(), 0), List.of(a, b));

        assertThat(result).contains(a);
    }

    @Test
    void picksHeterogeneousWorkerWithMoreHeadroom() {
        // worker A: 1/2 = 0.5, worker B: 1/100 = 0.01 -> B has far more headroom despite equal raw load
        WorkerSnapshot a = worker(2, 1);
        WorkerSnapshot b = worker(100, 1);

        Optional<WorkerSnapshot> result = strategy.selectWorker(new SchedulableJob(UUID.randomUUID(), 0), List.of(a, b));

        assertThat(result).contains(b);
    }
}
