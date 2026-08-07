package com.taskq.common.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * One stored chunk of container output, with the identifiers needed to trace it back through
 * the system. See docs/04-api-contracts.md (GET /api/v1/logs).
 */
public record LogEntryResponse(
        Long id,
        UUID jobId,
        String jobName,
        String executionId,
        int attemptNumber,
        UUID workerId,
        String containerId,
        String correlationId,
        String logLevel,
        String content,
        Instant loggedAt
) {
}
