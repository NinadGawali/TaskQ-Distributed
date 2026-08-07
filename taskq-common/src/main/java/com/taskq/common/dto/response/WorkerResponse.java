package com.taskq.common.dto.response;

import com.taskq.common.enums.WorkerStatus;

import java.time.Instant;
import java.util.UUID;

/** Full worker detail. See docs/04-api-contracts.md (GET /api/v1/workers/{workerId}). */
public record WorkerResponse(
        UUID workerId,
        String name,
        String host,
        int port,
        WorkerStatus status,
        int maxConcurrency,
        int currentLoad,
        Instant registeredAt,
        Instant lastHeartbeatAt,
        String version
) {
}
