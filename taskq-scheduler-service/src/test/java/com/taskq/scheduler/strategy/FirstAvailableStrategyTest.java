package com.taskq.scheduler.strategy;

import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FirstAvailableStrategyTest {

    private final FirstAvailableStrategy strategy = new FirstAvailableStrategy();

    @Test
    void returnsEmptyWhenNoWorkers() {
        assertThat(strategy.selectWorker(new SchedulableJob(UUID.randomUUID(), 0), List.of())).isEmpty();
    }

    @Test
    void alwaysReturnsFirstInList() {
        WorkerSnapshot first = WorkerSnapshot.builder()
                .workerId(UUID.randomUUID()).host("h").port(1).status(WorkerStatus.ONLINE)
                .maxConcurrency(1).currentLoad(0).build();
        WorkerSnapshot second = WorkerSnapshot.builder()
                .workerId(UUID.randomUUID()).host("h").port(2).status(WorkerStatus.ONLINE)
                .maxConcurrency(1).currentLoad(0).build();

        assertThat(strategy.selectWorker(new SchedulableJob(UUID.randomUUID(), 0), List.of(first, second)))
                .contains(first);
    }
}
