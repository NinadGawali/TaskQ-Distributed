package com.taskq.common.dto.request;

import com.taskq.common.enums.ExecutionStatus;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/**
 * Sent by a Worker back to the Scheduler to report execution progress/outcome.
 * See docs/04-api-contracts.md (Execution Callbacks).
 */
public record ExecutionCallbackRequest(
        @NotNull ExecutionStatus status,
        Integer exitCode,
        Instant startedAt,
        Instant completedAt,
        String containerId,
        String logs,
        String failureReason
) {
}
