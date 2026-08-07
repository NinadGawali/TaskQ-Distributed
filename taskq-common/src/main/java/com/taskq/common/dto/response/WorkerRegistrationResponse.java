package com.taskq.common.dto.response;

import com.taskq.common.enums.WorkerStatus;

import java.util.UUID;

/** Response to POST /api/v1/workers/register. */
public record WorkerRegistrationResponse(
        UUID workerId,
        WorkerStatus status,
        int heartbeatIntervalSeconds
) {
}
