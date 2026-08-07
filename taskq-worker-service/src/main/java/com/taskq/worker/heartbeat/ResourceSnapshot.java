package com.taskq.worker.heartbeat;

public record ResourceSnapshot(double cpuUsagePct, double memoryUsagePct, double diskUsagePct) {
}
