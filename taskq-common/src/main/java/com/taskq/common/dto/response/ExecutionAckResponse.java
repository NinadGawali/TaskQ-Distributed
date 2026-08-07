package com.taskq.common.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * Response to POST /worker/api/v1/execute. {@code accepted=false} (e.g. AT_CAPACITY) tells the
 * SchedulerEngine to requeue the job for a different worker — see docs/05-sequence-flows.md
 * (Scheduling & Execution Flow).
 */
public record ExecutionAckResponse(
        boolean accepted,
        UUID workerId,
        Instant acceptedAt,
        String reason
) {
    public static ExecutionAckResponse accepted(UUID workerId) {
        return new ExecutionAckResponse(true, workerId, Instant.now(), null);
    }

    public static ExecutionAckResponse rejected(UUID workerId, String reason) {
        return new ExecutionAckResponse(false, workerId, Instant.now(), reason);
    }
}
