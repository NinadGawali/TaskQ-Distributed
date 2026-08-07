package com.taskq.common.dto.request;

import java.util.Map;
import java.util.UUID;

/**
 * Dispatch payload the Scheduler sends to a Worker's {@code POST /worker/api/v1/execute}.
 * See docs/04-api-contracts.md (Worker Service API).
 */
public record JobExecutionRequest(
        UUID jobId,
        String executionId,
        int attemptNumber,
        String dockerImage,
        String dockerTag,
        Map<String, Object> payload,
        String correlationId,
        int timeoutSeconds
) {
}
