package com.taskq.scheduler.config;

import com.taskq.common.enums.SchedulingStrategyType;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Single typed binding for every {@code taskq.scheduler.*} property — the concrete
 * "configuration-driven design, no hardcoded values" mechanism referenced throughout
 * docs/02-low-level-design.md.
 */
@ConfigurationProperties(prefix = "taskq.scheduler")
public record SchedulerProperties(
        Heartbeat heartbeat,
        Engine engine,
        SchedulingStrategyType defaultStrategy,
        Queue queue,
        WorkerClient workerClient,
        Execution execution,
        Requeue requeue,
        Retry retry
) {
    public record Heartbeat(int timeoutSeconds, long healthSweepIntervalMs) {}

    public record Engine(long dispatchPollIntervalMs) {}

    public record Queue(String impl) {}

    public record WorkerClient(int connectTimeoutMs, int readTimeoutMs) {}

    public record Execution(int defaultTimeoutSeconds) {}

    public record Requeue(long noWorkerDelayMs, long dispatchFailedDelayMs) {}

    public record Retry(int defaultMaxRetries, long defaultInitialDelayMs, long defaultMaxDelayMs) {}
}
