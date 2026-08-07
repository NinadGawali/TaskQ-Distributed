package com.taskq.scheduler.registry;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory (V1) source of truth for worker liveness/capacity, kept consistent with the
 * {@code workers}/{@code worker_heartbeats} tables. Always fully reconstructable from
 * PostgreSQL plus fresh heartbeats — see docs/05-sequence-flows.md (Scheduler Restart flow)
 * and docs/12-future-extensibility.md for the planned Redis-backed replacement.
 */
public interface WorkerRegistry {

    void register(WorkerSnapshot worker);

    void updateHeartbeat(UUID workerId, WorkerMetricsSnapshot metrics);

    /** Optimistic local bump between dispatch and the worker's next heartbeat — see
     *  docs/05-sequence-flows.md (Scheduling & Execution Flow). */
    void incrementLoad(UUID workerId);

    Optional<WorkerSnapshot> find(UUID workerId);

    /** ONLINE workers with spare capacity, in registration order. */
    List<WorkerSnapshot> eligibleWorkers();

    void markOffline(UUID workerId);

    List<WorkerSnapshot> staleWorkers(Duration heartbeatTimeout);
}
