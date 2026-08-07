package com.taskq.scheduler.registry;

import com.taskq.common.enums.WorkerStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * V1 {@link WorkerRegistry}: a {@code ConcurrentHashMap} of immutable {@link WorkerSnapshot}s,
 * replaced wholesale on every update rather than mutated in place — safe for concurrent reads
 * from the scheduling loop while heartbeats arrive on request-handling threads.
 */
@Component
public class InMemoryWorkerRegistry implements WorkerRegistry {

    private final ConcurrentHashMap<UUID, WorkerSnapshot> workers = new ConcurrentHashMap<>();

    @Override
    public void register(WorkerSnapshot worker) {
        workers.put(worker.workerId(), worker);
    }

    @Override
    public void updateHeartbeat(UUID workerId, WorkerMetricsSnapshot metrics) {
        workers.computeIfPresent(workerId, (id, existing) -> existing.withHeartbeat(metrics.currentLoad(), Instant.now()));
    }

    @Override
    public void incrementLoad(UUID workerId) {
        workers.computeIfPresent(workerId, (id, existing) -> existing.withLoadDelta(1));
    }

    @Override
    public Optional<WorkerSnapshot> find(UUID workerId) {
        return Optional.ofNullable(workers.get(workerId));
    }

    @Override
    public List<WorkerSnapshot> eligibleWorkers() {
        return workers.values().stream()
                .filter(w -> w.status() == WorkerStatus.ONLINE)
                .filter(WorkerSnapshot::hasCapacity)
                .collect(Collectors.toList());
    }

    @Override
    public void markOffline(UUID workerId) {
        workers.computeIfPresent(workerId, (id, existing) -> existing.offline());
    }

    @Override
    public List<WorkerSnapshot> staleWorkers(Duration heartbeatTimeout) {
        Instant threshold = Instant.now().minus(heartbeatTimeout);
        return workers.values().stream()
                .filter(w -> w.status() == WorkerStatus.ONLINE)
                .filter(w -> w.lastHeartbeatAt() == null || w.lastHeartbeatAt().isBefore(threshold))
                .collect(Collectors.toList());
    }
}
