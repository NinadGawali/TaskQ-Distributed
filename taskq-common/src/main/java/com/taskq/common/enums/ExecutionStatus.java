package com.taskq.common.enums;

/**
 * State of a single {@code JobExecution} attempt — distinct from {@link JobStatus}, which
 * tracks the job as a whole across possibly many attempts (see docs/03-database-design.md,
 * "job_executions" rationale).
 */
public enum ExecutionStatus {
    DISPATCHED,
    DISPATCH_FAILED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    ORPHANED,
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }
}
