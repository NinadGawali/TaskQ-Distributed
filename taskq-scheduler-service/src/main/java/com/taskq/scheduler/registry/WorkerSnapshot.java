package com.taskq.scheduler.registry;

import com.taskq.common.enums.WorkerStatus;
import lombok.Builder;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable point-in-time view of a worker, consumed by {@code SchedulingStrategy}
 * implementations. Deliberately carries no JPA/Hibernate baggage — strategies must remain
 * pure functions over plain data (docs/06-scheduling-algorithms.md).
 */
@Builder
public record WorkerSnapshot(
        UUID workerId,
        String host,
        int port,
        WorkerStatus status,
        int maxConcurrency,
        int currentLoad,
        Instant lastHeartbeatAt
) {

    public boolean hasCapacity() {
        return currentLoad < maxConcurrency;
    }

    public double loadRatio() {
        return maxConcurrency == 0 ? 1.0 : (double) currentLoad / maxConcurrency;
    }

    public WorkerSnapshot withHeartbeat(int newLoad, Instant heartbeatAt) {
        return new WorkerSnapshot(workerId, host, port, WorkerStatus.ONLINE, maxConcurrency, newLoad, heartbeatAt);
    }

    public WorkerSnapshot withLoadDelta(int delta) {
        return new WorkerSnapshot(workerId, host, port, status, maxConcurrency,
                Math.max(0, currentLoad + delta), lastHeartbeatAt);
    }

    public WorkerSnapshot offline() {
        return new WorkerSnapshot(workerId, host, port, WorkerStatus.OFFLINE, maxConcurrency, currentLoad, lastHeartbeatAt);
    }
}
