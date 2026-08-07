package com.taskq.scheduler.registry;

/** Resource metrics reported in a single heartbeat call. */
public record WorkerMetricsSnapshot(
        int currentLoad,
        int runningContainers,
        double cpuUsagePct,
        double memoryUsagePct,
        double diskUsagePct,
        int availableCapacity
) {
}
