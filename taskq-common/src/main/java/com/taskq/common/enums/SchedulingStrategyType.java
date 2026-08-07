package com.taskq.common.enums;

/**
 * Identifies which {@code SchedulingStrategy} implementation should select a worker for a job.
 * See docs/06-scheduling-algorithms.md for the semantics of each.
 */
public enum SchedulingStrategyType {
    FIRST_AVAILABLE,
    ROUND_ROBIN,
    LEAST_LOADED,
    PRIORITY
}
