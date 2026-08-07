package com.taskq.common.dto.response;

import java.time.Instant;

/** Standard error envelope for every 4xx/5xx response. See docs/04-api-contracts.md. */
public record ErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String correlationId,
        String path
) {
}
