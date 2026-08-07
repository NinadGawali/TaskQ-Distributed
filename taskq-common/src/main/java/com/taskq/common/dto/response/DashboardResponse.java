package com.taskq.common.dto.response;

import com.taskq.common.enums.SchedulingStrategyType;

import java.util.List;
import java.util.Map;

/** Single aggregate payload for the dashboard landing page. See docs/04-api-contracts.md. */
public record DashboardResponse(
        Totals totals,
        int queueSize,
        Workers workers,
        double successRatePct,
        double failureRatePct,
        Long avgExecutionTimeMs,
        Long avgQueueWaitMs,
        SchedulingStrategyType activeStrategy,
        long totalRetries,
        List<ActivityItem> recentActivity
) {
    public record Totals(long queued, long assigned, long running, long retrying,
                          long succeeded, long failed, long cancelled, long total) {
    }

    public record Workers(long online, long offline, int runningContainers,
                           double utilizationPct, Map<String, Double> resourceAverages) {
    }

    public record ActivityItem(String jobId, String jobName, String type, String reason, String at) {
    }
}
