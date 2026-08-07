package com.taskq.common.dto.response;

import com.taskq.common.enums.ExecutionStatus;

import java.time.Instant;
import java.util.UUID;

/** One execution attempt. See docs/04-api-contracts.md (GET /api/v1/jobs/{jobId}/executions). */
public record JobExecutionResponse(
        UUID id,
        UUID jobId,
        UUID workerId,
        int attemptNumber,
        String executionId,
        ExecutionStatus status,
        String containerId,
        Integer exitCode,
        Instant dispatchedAt,
        Instant startedAt,
        Instant completedAt,
        Long durationMs,
        String failureReason
) {
}
