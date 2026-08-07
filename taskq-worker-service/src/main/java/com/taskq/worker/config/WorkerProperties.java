package com.taskq.worker.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Single typed binding for every {@code taskq.worker.*} property. */
@ConfigurationProperties(prefix = "taskq.worker")
public record WorkerProperties(
        String name,
        String schedulerUrl,
        String host,
        int port,
        int maxConcurrency,
        String version,
        Heartbeat heartbeat,
        Docker docker,
        Registration registration
) {
    public record Heartbeat(long intervalMs) {}

    /**
     * {@code registryPrefix} is prepended to job image names that do not already carry a
     * registry host — empty for local development, the ECR host on AWS. Keeps job payloads
     * portable across environments (see infra/terraform and docs/09-docker-jobs.md).
     */
    public record Docker(long memoryLimitBytes, double cpuLimit, int pullTimeoutSeconds,
                          int defaultExecutionTimeoutSeconds, boolean alwaysPullImages,
                          String registryPrefix) {}

    public record Registration(long initialBackoffMs, long maxBackoffMs) {}
}
