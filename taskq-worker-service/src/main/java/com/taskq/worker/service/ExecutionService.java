package com.taskq.worker.service;

import com.taskq.common.dto.request.JobExecutionRequest;
import com.taskq.common.dto.response.ExecutionAckResponse;
import com.taskq.common.enums.ExecutionStatus;
import com.taskq.worker.concurrency.ExecutionLoadTracker;
import com.taskq.worker.config.WorkerProperties;
import com.taskq.worker.docker.ContainerResult;
import com.taskq.worker.docker.DockerExecutor;
import com.taskq.worker.registration.WorkerIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.concurrent.ExecutorService;

/**
 * Accepts a job, submits it to the bounded execution pool, and drives it through
 * DockerExecutor + CallbackService. Contains NO scheduling logic — it only executes what the
 * Scheduler already decided (docs/01-high-level-design.md).
 */
@Service
public class ExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionService.class);
    private static final String MDC_CORRELATION_KEY = "correlationId";

    private final ExecutorService executorService;
    private final ExecutionLoadTracker loadTracker;
    private final DockerExecutor dockerExecutor;
    private final CallbackService callbackService;
    private final WorkerProperties properties;
    private final WorkerIdentity identity;

    public ExecutionService(ExecutorService executorService, ExecutionLoadTracker loadTracker,
                             DockerExecutor dockerExecutor, CallbackService callbackService,
                             WorkerProperties properties, WorkerIdentity identity) {
        this.executorService = executorService;
        this.loadTracker = loadTracker;
        this.dockerExecutor = dockerExecutor;
        this.callbackService = callbackService;
        this.properties = properties;
        this.identity = identity;
    }

    public ExecutionAckResponse submit(JobExecutionRequest request) {
        if (!loadTracker.tryAcquire(properties.maxConcurrency())) {
            log.info("Rejecting execution {} — at capacity ({}/{})",
                    request.executionId(), loadTracker.current(), properties.maxConcurrency());
            return ExecutionAckResponse.rejected(identity.getWorkerId(), "AT_CAPACITY");
        }

        executorService.submit(() -> runExecution(request));
        return ExecutionAckResponse.accepted(identity.getWorkerId());
    }

    public void cancel(String executionId) {
        dockerExecutor.cancel(executionId);
    }

    private void runExecution(JobExecutionRequest request) {
        MDC.put(MDC_CORRELATION_KEY, request.correlationId());
        Instant startedAt = Instant.now();
        try {
            callbackService.reportRunning(request.jobId(), request.executionId(), request.correlationId(), startedAt);

            ContainerResult result = dockerExecutor.execute(request);

            ExecutionStatus status = result.exitCode() == 0 ? ExecutionStatus.SUCCEEDED : ExecutionStatus.FAILED;
            String failureReason = status == ExecutionStatus.FAILED
                    ? (result.timedOut() ? "Execution exceeded timeout" : "Container exited with code " + result.exitCode())
                    : null;

            callbackService.reportTerminal(request.jobId(), request.executionId(), request.correlationId(),
                    status, result.exitCode(), result.startedAt(), result.completedAt(),
                    result.containerId(), result.logs(), failureReason);
        } catch (Exception e) {
            log.error("Unhandled error executing job {} (execution {})", request.jobId(), request.executionId(), e);
            callbackService.reportTerminal(request.jobId(), request.executionId(), request.correlationId(),
                    ExecutionStatus.FAILED, null, startedAt, Instant.now(), null, null,
                    "Worker error: " + e.getMessage());
        } finally {
            loadTracker.release();
            MDC.remove(MDC_CORRELATION_KEY);
        }
    }
}
