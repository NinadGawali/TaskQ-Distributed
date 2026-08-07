package com.taskq.common.dto.response;

import com.taskq.common.enums.JobStatus;

import java.time.Instant;
import java.util.UUID;

/** Row shape for the Jobs list page. See docs/10-frontend-design.md (Jobs list). */
public record JobSummaryResponse(
        UUID jobId,
        String name,
        JobStatus status,
        int priority,
        UUID assignedWorkerId,
        Instant createdAt,
        Long executionDurationMs
) {
}
