package com.taskq.common.dto.response;

import com.taskq.common.enums.JobStatus;
import com.taskq.common.enums.SchedulingStrategyType;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Full job detail. See docs/04-api-contracts.md (GET /api/v1/jobs/{jobId}). */
public record JobResponse(
        UUID jobId,
        String name,
        String description,
        String dockerImage,
        String dockerTag,
        Map<String, Object> payload,
        int priority,
        SchedulingStrategyType schedulingStrategy,
        JobStatus status,
        UUID assignedWorkerId,
        String correlationId,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        Integer lastExitCode,
        Long executionDurationMs
) {
}
