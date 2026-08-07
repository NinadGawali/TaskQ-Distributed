package com.taskq.common.enums;

/** Liveness state of a registered worker, as tracked by the Scheduler's WorkerRegistry. */
public enum WorkerStatus {
    ONLINE,
    OFFLINE
}
