package com.taskq.common.dto.response;

import com.taskq.common.enums.JobStatus;

import java.time.Instant;

/** One status transition. See docs/04-api-contracts.md (GET /api/v1/jobs/{jobId}/history). */
public record JobHistoryResponse(
        Long id,
        JobStatus previousStatus,
        JobStatus newStatus,
        String reason,
        Instant occurredAt
) {
}
