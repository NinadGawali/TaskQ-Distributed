package com.taskq.common.dto.response;

import com.taskq.common.enums.JobStatus;

import java.time.Instant;
import java.util.UUID;

/** Response to POST /api/v1/jobs. */
public record JobCreatedResponse(
        UUID jobId,
        JobStatus status,
        String correlationId,
        Instant createdAt
) {
}
