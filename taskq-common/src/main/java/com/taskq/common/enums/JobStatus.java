package com.taskq.common.enums;

/**
 * Lifecycle states of a {@code Job}. Transitions are recorded verbatim in {@code job_history}
 * (see docs/03-database-design.md) so this enum is the vocabulary for that audit trail too.
 */
public enum JobStatus {
    QUEUED,
    ASSIGNED,
    RUNNING,
    RETRYING,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }
}
