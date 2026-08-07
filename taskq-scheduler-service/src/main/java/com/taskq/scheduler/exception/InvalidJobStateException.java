package com.taskq.scheduler.exception;

/** Thrown when a requested transition (e.g. cancel) is not valid from the job's current state. */
public class InvalidJobStateException extends RuntimeException {
    public InvalidJobStateException(String message) {
        super(message);
    }
}
