package com.taskq.scheduler.strategy;

import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RoundRobinStrategyTest {

    private WorkerSnapshot worker() {
        return WorkerSnapshot.builder()
                .workerId(UUID.randomUUID()).host("h").port(8081)
                .status(WorkerStatus.ONLINE).maxConcurrency(4).currentLoad(0).build();
    }

    @Test
    void returnsEmptyWhenNoWorkers() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        assertThat(strategy.selectWorker(new SchedulableJob(UUID.randomUUID(), 0), List.of())).isEmpty();
    }

    @Test
    void cyclesThroughWorkersInOrder() {
        RoundRobinStrategy strategy = new RoundRobinStrategy();
        List<WorkerSnapshot> workers = List.of(worker(), worker(), worker());
        SchedulableJob job = new SchedulableJob(UUID.randomUUID(), 0);

        Optional<WorkerSnapshot> first = strategy.selectWorker(job, workers);
        Optional<WorkerSnapshot> second = strategy.selectWorker(job, workers);
        Optional<WorkerSnapshot> third = strategy.selectWorker(job, workers);
        Optional<WorkerSnapshot> fourth = strategy.selectWorker(job, workers); // wraps back to index 0

        assertThat(first).contains(workers.get(0));
        assertThat(second).contains(workers.get(1));
        assertThat(third).contains(workers.get(2));
        assertThat(fourth).contains(workers.get(0));
    }
}
