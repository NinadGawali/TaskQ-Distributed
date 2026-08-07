package com.taskq.common.dto.request;

import jakarta.validation.constraints.Min;

/** Sent by a Worker every 5s. See docs/05-sequence-flows.md (Heartbeat Flow). */
public record HeartbeatRequest(
        @Min(0) int currentLoad,
        @Min(0) int runningContainers,
        double cpuUsagePct,
        double memoryUsagePct,
        double diskUsagePct,
        @Min(0) int availableCapacity
) {
}
