package com.taskq.worker.service;

import com.taskq.common.dto.request.ExecutionCallbackRequest;
import com.taskq.common.enums.ExecutionStatus;
import com.taskq.worker.config.WorkerProperties;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.UUID;

/**
 * Reports execution progress/outcome back to the Scheduler. Each report is a concrete
 * {@link AbstractExecutionCallbackHandler} supplying only the varying payload — see that
 * class for the shared retry/transport skeleton.
 */
@Service
public class CallbackService {

    private final RestClient restClient;
    private final WorkerProperties properties;

    public CallbackService(RestClient.Builder builder, WorkerProperties properties) {
        this.restClient = builder.build();
        this.properties = properties;
    }

    public void reportRunning(UUID jobId, String executionId, String correlationId, Instant startedAt) {
        new AbstractExecutionCallbackHandler(restClient, properties, correlationId) {
            @Override
            protected ExecutionCallbackRequest buildPayload() {
                return new ExecutionCallbackRequest(ExecutionStatus.RUNNING, null, startedAt, null, null, null, null);
            }
        }.send(jobId, executionId);
    }

    public void reportTerminal(UUID jobId, String executionId, String correlationId, ExecutionStatus status,
                                Integer exitCode, Instant startedAt, Instant completedAt, String containerId,
                                String logs, String failureReason) {
        new AbstractExecutionCallbackHandler(restClient, properties, correlationId) {
            @Override
            protected ExecutionCallbackRequest buildPayload() {
                return new ExecutionCallbackRequest(status, exitCode, startedAt, completedAt, containerId, logs, failureReason);
            }
        }.send(jobId, executionId);
    }
}
