package com.taskq.scheduler.registry;

import com.taskq.common.enums.WorkerStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryWorkerRegistryTest {

    private final InMemoryWorkerRegistry registry = new InMemoryWorkerRegistry();

    private WorkerSnapshot snapshot(UUID id, int maxConcurrency, int currentLoad, Instant lastHeartbeat) {
        return WorkerSnapshot.builder()
                .workerId(id).host("h").port(8081).status(WorkerStatus.ONLINE)
                .maxConcurrency(maxConcurrency).currentLoad(currentLoad).lastHeartbeatAt(lastHeartbeat).build();
    }

    @Test
    void eligibleWorkersExcludesOfflineWorkers() {
        UUID id = UUID.randomUUID();
        registry.register(snapshot(id, 4, 0, Instant.now()));
        assertThat(registry.eligibleWorkers()).hasSize(1);

        registry.markOffline(id);

        assertThat(registry.eligibleWorkers()).isEmpty();
    }

    @Test
    void eligibleWorkersExcludesWorkersAtCapacity() {
        registry.register(snapshot(UUID.randomUUID(), 2, 2, Instant.now()));
        assertThat(registry.eligibleWorkers()).isEmpty();
    }

    @Test
    void staleWorkersDetectsMissedHeartbeats() {
        UUID stale = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        registry.register(snapshot(stale, 4, 0, Instant.now().minusSeconds(60)));
        registry.register(snapshot(fresh, 4, 0, Instant.now()));

        assertThat(registry.staleWorkers(Duration.ofSeconds(15)))
                .extracting(WorkerSnapshot::workerId)
                .containsExactly(stale);
    }

    @Test
    void incrementLoadRaisesCurrentLoad() {
        UUID id = UUID.randomUUID();
        registry.register(snapshot(id, 4, 0, Instant.now()));

        registry.incrementLoad(id);

        assertThat(registry.find(id)).isPresent().get()
                .extracting(WorkerSnapshot::currentLoad).isEqualTo(1);
    }

    /**
     * Regression test. {@code updateHeartbeat} is a no-op for an unknown worker (it uses
     * computeIfPresent), which is correct in isolation — but it means the registry can only
     * be repopulated via {@code register}. HeartbeatService is responsible for re-admitting
     * an unknown-but-heartbeating worker after a Scheduler restart; without that, a restarted
     * Scheduler ignores heartbeats forever and stalls every queued job. This test pins the
     * registry-side behaviour that made the bug possible so the contract stays explicit.
     */
    @Test
    void updateHeartbeatDoesNotResurrectUnknownWorker() {
        UUID unknown = UUID.randomUUID();

        registry.updateHeartbeat(unknown, new WorkerMetricsSnapshot(0, 0, 1.0, 1.0, 1.0, 4));

        assertThat(registry.find(unknown)).isEmpty();
        assertThat(registry.eligibleWorkers()).isEmpty();
    }

    @Test
    void registerMakesPreviouslyUnknownWorkerEligible() {
        UUID id = UUID.randomUUID();
        assertThat(registry.eligibleWorkers()).isEmpty();

        registry.register(snapshot(id, 4, 0, Instant.now()));

        assertThat(registry.eligibleWorkers()).extracting(WorkerSnapshot::workerId).containsExactly(id);
    }
}
