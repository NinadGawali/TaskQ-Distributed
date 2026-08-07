package com.taskq.scheduler.strategy;

import java.util.UUID;

/**
 * The minimal view of a job a {@link SchedulingStrategy} needs. Deliberately not the JPA
 * {@code Job} entity — strategies must stay pure functions over plain data with zero
 * persistence coupling (docs/02-low-level-design.md, layering rules).
 */
public record SchedulableJob(UUID jobId, int priority) {
}
