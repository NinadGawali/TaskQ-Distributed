package com.taskq.common.dto.response;

import java.time.Instant;

/** Response to POST /api/v1/workers/{workerId}/heartbeats. */
public record HeartbeatAckResponse(
        boolean acknowledged,
        Instant serverTime
) {
}
