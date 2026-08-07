package com.taskq.worker.registration;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Holds the identity assigned by the Scheduler on registration. Nothing else in the worker
 * (heartbeats, execution acceptance) proceeds until this is populated — see
 * docs/05-sequence-flows.md (Worker Registration Flow): "does not start accepting /execute
 * calls until registered."
 */
@Component
public class WorkerIdentity {

    private volatile UUID workerId;
    private volatile int heartbeatIntervalSeconds = 5;

    public void assign(UUID workerId, int heartbeatIntervalSeconds) {
        this.workerId = workerId;
        this.heartbeatIntervalSeconds = heartbeatIntervalSeconds;
    }

    public boolean isRegistered() {
        return workerId != null;
    }

    public UUID getWorkerId() {
        if (workerId == null) {
            throw new IllegalStateException("Worker is not registered with the Scheduler yet");
        }
        return workerId;
    }

    public int getHeartbeatIntervalSeconds() {
        return heartbeatIntervalSeconds;
    }
}
