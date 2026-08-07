package com.taskq.scheduler.worker;

import com.taskq.common.dto.request.JobExecutionRequest;
import com.taskq.common.dto.response.ExecutionAckResponse;
import com.taskq.scheduler.registry.WorkerSnapshot;

/**
 * Outbound client to Worker services — NOT worker business logic, just the transport.
 * Swapping REST for gRPC later means a new implementation of this interface only; see
 * docs/12-future-extensibility.md.
 */
public interface WorkerClient {

    ExecutionAckResponse dispatch(WorkerSnapshot worker, JobExecutionRequest request);

    void cancel(WorkerSnapshot worker, String executionId);
}
