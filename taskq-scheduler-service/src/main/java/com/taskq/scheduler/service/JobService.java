package com.taskq.scheduler.service;

import com.taskq.common.dto.request.ExecutionCallbackRequest;
import com.taskq.common.dto.request.JobSubmitRequest;
import com.taskq.common.dto.response.JobCreatedResponse;
import com.taskq.common.dto.response.JobExecutionResponse;
import com.taskq.common.dto.response.JobHistoryResponse;
import com.taskq.common.dto.response.JobResponse;
import com.taskq.common.dto.response.JobSummaryResponse;
import com.taskq.common.dto.response.LogEntryResponse;
import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.JobHistory;
import com.taskq.scheduler.exception.InvalidJobStateException;
import com.taskq.scheduler.exception.ResourceNotFoundException;
import com.taskq.scheduler.queue.JobQueuePublisher;
import com.taskq.scheduler.queue.QueuedJob;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.JobExecutionRepository;
import com.taskq.scheduler.repository.JobHistoryRepository;
import com.taskq.scheduler.repository.JobRepository;
import com.taskq.scheduler.repository.JobSpecifications;
import com.taskq.scheduler.worker.WorkerClient;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates the job lifecycle: submission, queries, cancellation, and execution callbacks
 * from Workers. Controllers delegate here; this class owns all business logic
 * (docs/02-low-level-design.md, layering rules).
 */
@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobHistoryRepository jobHistoryRepository;
    private final JobQueuePublisher jobQueuePublisher;
    private final WorkerRegistry workerRegistry;
    private final WorkerClient workerClient;
    private final RetryService retryService;
    private final ExecutionLogService executionLogService;

    public JobService(JobRepository jobRepository, JobExecutionRepository jobExecutionRepository,
                       JobHistoryRepository jobHistoryRepository, JobQueuePublisher jobQueuePublisher,
                       WorkerRegistry workerRegistry, WorkerClient workerClient, RetryService retryService,
                       ExecutionLogService executionLogService) {
        this.executionLogService = executionLogService;
        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobHistoryRepository = jobHistoryRepository;
        this.jobQueuePublisher = jobQueuePublisher;
        this.workerRegistry = workerRegistry;
        this.workerClient = workerClient;
        this.retryService = retryService;
    }

    /**
     * Rebuilds the in-memory queue from durable state on startup — the in-memory queue is a
     * disposable cache, PostgreSQL is the source of truth. See docs/05-sequence-flows.md
     * (Scheduler Restart flow).
     */
    @PostConstruct
    void restoreQueueFromDatabase() {
        List<Job> pending = jobRepository.findByStatusIn(List.of(JobStatus.QUEUED, JobStatus.RETRYING));
        pending.forEach(job -> jobQueuePublisher.publish(QueuedJob.readyNow(job.getId(), job.getPriority())));
        if (!pending.isEmpty()) {
            log.info("Restored {} pending jobs into the queue on startup", pending.size());
        }

        List<Job> midFlight = jobRepository.findByStatusIn(List.of(JobStatus.ASSIGNED, JobStatus.RUNNING));
        for (Job job : midFlight) {
            List<JobExecution> executions = jobExecutionRepository.findByJobIdOrderByAttemptNumberAsc(job.getId());
            executions.stream()
                    .filter(e -> !e.getStatus().isTerminal())
                    .reduce((first, second) -> second) // latest attempt
                    .ifPresent(execution -> {
                        execution.setStatus(ExecutionStatus.ORPHANED);
                        execution.setFailureReason("Scheduler restarted mid-execution");
                        execution.setCompletedAt(Instant.now());
                        jobExecutionRepository.save(execution);
                        long attempts = jobExecutionRepository.countByJobId(job.getId());
                        retryService.evaluate(job, execution, attempts);
                    });
        }
        if (!midFlight.isEmpty()) {
            log.info("Reconciled {} mid-flight jobs as ORPHANED on startup", midFlight.size());
        }
    }

    @Transactional
    public JobCreatedResponse submitJob(JobSubmitRequest request) {
        Job job = Job.builder()
                .name(request.name())
                .description(request.description())
                .dockerImage(request.dockerImage())
                .dockerTag(request.dockerTag())
                .payload(request.payload())
                .priority(request.priority())
                .schedulingStrategy(request.schedulingStrategy())
                .maxRetries(request.retryPolicy().maxRetries())
                .retryPolicyType(request.retryPolicy().type())
                .retryInitialDelayMs(request.retryPolicy().initialDelayMs())
                .retryMaxDelayMs(request.retryPolicy().maxDelayMs())
                .status(JobStatus.QUEUED)
                .correlationId("c-" + UUID.randomUUID())
                .build();
        job = jobRepository.save(job);

        jobHistoryRepository.save(JobHistory.builder()
                .job(job).previousStatus(null).newStatus(JobStatus.QUEUED).reason("Job submitted").build());

        // Published only after this transaction commits — the engine reads the job back by ID
        // on its own connection, so an ID published pre-commit is a job it cannot yet see.
        jobQueuePublisher.publish(QueuedJob.readyNow(job.getId(), job.getPriority()));
        log.info("Job {} submitted and queued (correlationId={})", job.getId(), job.getCorrelationId());

        return new JobCreatedResponse(job.getId(), job.getStatus(), job.getCorrelationId(), job.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public JobResponse getJob(UUID jobId) {
        return toResponse(findOrThrow(jobId));
    }

    @Transactional(readOnly = true)
    public Page<JobSummaryResponse> listJobs(JobStatus status, String search, Pageable pageable) {
        // Filtering happens in the database so a search covers every job, not just the page
        // that happens to be loaded (docs/04-api-contracts.md).
        return jobRepository.findAll(JobSpecifications.matching(status, search), pageable)
                .map(this::toSummary);
    }

    @Transactional(readOnly = true)
    public List<JobExecutionResponse> getExecutions(UUID jobId) {
        findOrThrow(jobId);
        return jobExecutionRepository.findByJobIdOrderByAttemptNumberAsc(jobId).stream()
                .map(this::toExecutionResponse)
                .toList();
    }

    /**
     * Logs for a job. Validates the job exists first so an unknown id is a 404 rather than a
     * misleading empty list.
     */
    @Transactional(readOnly = true)
    public List<LogEntryResponse> getLogs(UUID jobId, UUID executionId) {
        findOrThrow(jobId);
        return executionId != null
                ? executionLogService.logsForExecution(executionId)
                : executionLogService.logsForJob(jobId);
    }

    @Transactional(readOnly = true)
    public List<JobHistoryResponse> getHistory(UUID jobId) {
        findOrThrow(jobId);
        return jobHistoryRepository.findByJobIdOrderByOccurredAtAsc(jobId).stream()
                .map(h -> new JobHistoryResponse(h.getId(), h.getPreviousStatus(), h.getNewStatus(),
                        h.getReason(), h.getOccurredAt()))
                .toList();
    }

    @Transactional
    public JobResponse cancelJob(UUID jobId) {
        Job job = findOrThrow(jobId);
        if (job.getStatus().isTerminal()) {
            throw new InvalidJobStateException("Job " + jobId + " is already " + job.getStatus() + " and cannot be cancelled");
        }

        JobStatus previousStatus = job.getStatus();
        if (previousStatus == JobStatus.QUEUED || previousStatus == JobStatus.RETRYING) {
            // Still sitting in the in-memory queue; JobDispatcher checks status before
            // dispatching and will skip it — no need to remove it from the queue explicitly.
            job.setStatus(JobStatus.CANCELLED);
            job.setCompletedAt(Instant.now());
            jobRepository.save(job);
            jobHistoryRepository.save(JobHistory.builder()
                    .job(job).previousStatus(previousStatus).newStatus(JobStatus.CANCELLED)
                    .reason("Cancelled while queued").build());
        } else {
            // ASSIGNED/RUNNING: request cancellation from the worker; the final CANCELLED
            // status is applied when its callback arrives (see handleExecutionCallback),
            // keeping the callback path the single source of truth for terminal state.
            latestNonTerminalExecution(job).ifPresentOrElse(
                    execution -> workerRegistry.find(job.getAssignedWorker().getId())
                            .ifPresentOrElse(
                                    (WorkerSnapshot worker) -> workerClient.cancel(worker, execution.getExecutionId()),
                                    () -> log.warn("Worker for job {} not found in registry; cancellation request dropped", jobId)),
                    () -> log.warn("No active execution found for job {} in state {}", jobId, previousStatus));
        }
        return toResponse(job);
    }

    @Transactional
    public void handleExecutionCallback(UUID jobId, String executionId, ExecutionCallbackRequest callback) {
        JobExecution execution = jobExecutionRepository.findByExecutionId(executionId)
                .orElseThrow(() -> new ResourceNotFoundException("Execution " + executionId + " not found"));
        if (!execution.getJob().getId().equals(jobId)) {
            throw new IllegalArgumentException("Execution " + executionId + " does not belong to job " + jobId);
        }
        if (execution.getStatus().isTerminal()) {
            log.info("Ignoring duplicate callback for already-terminal execution {}", executionId);
            return;
        }

        execution.setStatus(callback.status());
        execution.setExitCode(callback.exitCode());
        execution.setContainerId(callback.containerId());
        execution.setStartedAt(callback.startedAt());
        execution.setCompletedAt(callback.completedAt());
        execution.setFailureReason(callback.failureReason());
        if (callback.startedAt() != null && callback.completedAt() != null) {
            execution.setDurationMs(Duration.between(callback.startedAt(), callback.completedAt()).toMillis());
        }
        jobExecutionRepository.save(execution);

        // Container output arrives on the callback and was previously dropped on the floor —
        // execution_logs stayed empty, so the logs API and viewer had nothing to show.
        executionLogService.capture(execution, callback.logs());

        Job job = execution.getJob();
        JobStatus previousStatus = job.getStatus();

        switch (callback.status()) {
            case RUNNING -> {
                job.setStatus(JobStatus.RUNNING);
                if (job.getStartedAt() == null) job.setStartedAt(callback.startedAt());
                jobRepository.save(job);
                recordHistory(job, previousStatus, JobStatus.RUNNING, "Execution reported RUNNING");
            }
            case SUCCEEDED -> {
                job.setStatus(JobStatus.SUCCEEDED);
                job.setCompletedAt(callback.completedAt());
                job.setLastExitCode(callback.exitCode());
                job.setExecutionDurationMs(execution.getDurationMs());
                jobRepository.save(job);
                recordHistory(job, previousStatus, JobStatus.SUCCEEDED, "Execution succeeded");
            }
            case CANCELLED -> {
                job.setStatus(JobStatus.CANCELLED);
                job.setCompletedAt(Instant.now());
                jobRepository.save(job);
                recordHistory(job, previousStatus, JobStatus.CANCELLED, "Execution cancelled");
            }
            case FAILED -> {
                long attemptsSoFar = jobExecutionRepository.countByJobId(job.getId());
                retryService.evaluate(job, execution, attemptsSoFar);
            }
            default -> log.warn("Unexpected terminal callback status {} for execution {}", callback.status(), executionId);
        }
    }

    private Optional<JobExecution> latestNonTerminalExecution(Job job) {
        List<JobExecution> executions = jobExecutionRepository.findByJobIdOrderByAttemptNumberAsc(job.getId());
        return executions.stream().filter(e -> !e.getStatus().isTerminal()).reduce((a, b) -> b);
    }

    private void recordHistory(Job job, JobStatus previous, JobStatus next, String reason) {
        jobHistoryRepository.save(JobHistory.builder().job(job).previousStatus(previous).newStatus(next).reason(reason).build());
    }

    private Job findOrThrow(UUID jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job " + jobId + " not found"));
    }

    private JobResponse toResponse(Job job) {
        return new JobResponse(
                job.getId(), job.getName(), job.getDescription(), job.getDockerImage(), job.getDockerTag(),
                job.getPayload(), job.getPriority(), job.getSchedulingStrategy(), job.getStatus(),
                job.getAssignedWorker() != null ? job.getAssignedWorker().getId() : null,
                job.getCorrelationId(), job.getCreatedAt(), job.getStartedAt(), job.getCompletedAt(),
                job.getLastExitCode(), job.getExecutionDurationMs());
    }

    private JobExecutionResponse toExecutionResponse(JobExecution execution) {
        return new JobExecutionResponse(
                execution.getId(), execution.getJob().getId(),
                execution.getWorker() != null ? execution.getWorker().getId() : null,
                execution.getAttemptNumber(), execution.getExecutionId(), execution.getStatus(),
                execution.getContainerId(), execution.getExitCode(), execution.getDispatchedAt(),
                execution.getStartedAt(), execution.getCompletedAt(), execution.getDurationMs(),
                execution.getFailureReason());
    }

    private JobSummaryResponse toSummary(Job job) {
        return new JobSummaryResponse(
                job.getId(), job.getName(), job.getStatus(), job.getPriority(),
                job.getAssignedWorker() != null ? job.getAssignedWorker().getId() : null,
                job.getCreatedAt(), job.getExecutionDurationMs());
    }
}
