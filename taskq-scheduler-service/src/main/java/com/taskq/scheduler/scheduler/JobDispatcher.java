package com.taskq.scheduler.scheduler;

import com.taskq.common.dto.request.JobExecutionRequest;
import com.taskq.common.dto.response.ExecutionAckResponse;
import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.config.SchedulerProperties;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.JobHistory;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.queue.JobQueue;
import com.taskq.scheduler.queue.QueuedJob;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.JobExecutionRepository;
import com.taskq.scheduler.repository.JobHistoryRepository;
import com.taskq.scheduler.repository.JobRepository;
import com.taskq.scheduler.repository.WorkerRepository;
import com.taskq.scheduler.strategy.SchedulableJob;
import com.taskq.scheduler.strategy.SchedulingStrategy;
import com.taskq.scheduler.strategy.SchedulingStrategyFactory;
import com.taskq.scheduler.worker.WorkerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Executes exactly one tick of the {@link SchedulerEngine} loop: dequeue -> select a worker ->
 * dispatch. This is the composition root that's allowed to call both {@link JobQueue} and
 * {@link WorkerClient} — see docs/02-low-level-design.md (layering rules) and
 * docs/05-sequence-flows.md (Scheduling & Execution Flow) for the exact branches implemented
 * here.
 *
 * <p>Deliberately does NOT wrap the whole dispatch in one transaction — the outbound HTTP call
 * to the worker must never happen while holding open a database transaction/connection.
 * Each repository write is its own short transaction (Spring Data's default), which is safe
 * because V1 has exactly one SchedulerEngine thread driving dispatch.
 */
@Component
public class JobDispatcher {

    private static final Logger log = LoggerFactory.getLogger(JobDispatcher.class);
    private static final long STARVATION_LOG_INTERVAL_MS = 30_000;
    private static final int MAX_LOOKUP_MISSES = 5;

    /** Millis when the current starvation stretch began; 0 when workers are available. */
    private final java.util.concurrent.atomic.AtomicLong starvedSince = new java.util.concurrent.atomic.AtomicLong(0L);
    private final java.util.concurrent.atomic.AtomicLong lastStarvationLog = new java.util.concurrent.atomic.AtomicLong(0L);

    private final JobRepository jobRepository;
    private final WorkerRepository workerRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final JobHistoryRepository jobHistoryRepository;
    private final JobQueue jobQueue;
    private final WorkerRegistry workerRegistry;
    private final SchedulingStrategyFactory strategyFactory;
    private final WorkerClient workerClient;
    private final SchedulerProperties properties;

    public JobDispatcher(JobRepository jobRepository, WorkerRepository workerRepository,
                          JobExecutionRepository jobExecutionRepository, JobHistoryRepository jobHistoryRepository,
                          JobQueue jobQueue, WorkerRegistry workerRegistry, SchedulingStrategyFactory strategyFactory,
                          WorkerClient workerClient, SchedulerProperties properties) {
        this.jobRepository = jobRepository;
        this.workerRepository = workerRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobHistoryRepository = jobHistoryRepository;
        this.jobQueue = jobQueue;
        this.workerRegistry = workerRegistry;
        this.strategyFactory = strategyFactory;
        this.workerClient = workerClient;
        this.properties = properties;
    }

    /**
     * Surfaces "queue has work but no worker can take it" at WARN instead of DEBUG, throttled
     * so the tight requeue loop can't flood the log. Starvation was previously only visible at
     * DEBUG, which meant a stalled cluster looked completely silent — the single most
     * misleading state this service can be in, since every other signal (process up, API
     * responsive, heartbeats fine) still looks healthy.
     */
    private void reportStarvation(java.util.UUID jobId) {
        long now = System.currentTimeMillis();
        long since = starvedSince.get();
        if (since == 0L) {
            starvedSince.set(now);
            log.warn("No eligible workers — job {} requeued; jobs will stall until a worker is ONLINE with capacity", jobId);
            lastStarvationLog.set(now);
        } else if (now - lastStarvationLog.get() >= STARVATION_LOG_INTERVAL_MS) {
            lastStarvationLog.set(now);
            log.warn("Still no eligible workers after {}s — {} job(s) waiting in queue",
                    (now - since) / 1000, jobQueue.size());
        }
    }

    public void dispatch(QueuedJob queuedJob) {
        Optional<Job> jobOpt = jobRepository.findById(queuedJob.jobId());
        if (jobOpt.isEmpty()) {
            // Do NOT treat "not found" as terminal. Dropping the handle here is how a job
            // could be lost outright: it stays QUEUED in the database with nothing left in the
            // queue pointing at it, so it never runs again until a scheduler restart rebuilds
            // the queue. Retry a bounded number of times before giving up.
            if (queuedJob.lookupMisses() < MAX_LOOKUP_MISSES) {
                log.warn("Job {} not found on dequeue (attempt {}/{}), requeueing",
                        queuedJob.jobId(), queuedJob.lookupMisses() + 1, MAX_LOOKUP_MISSES);
                jobQueue.enqueueDelayed(queuedJob.withLookupMiss(),
                        Duration.ofMillis(properties.requeue().dispatchFailedDelayMs()));
            } else {
                log.error("Job {} still not found after {} attempts — dropping it from the queue",
                        queuedJob.jobId(), MAX_LOOKUP_MISSES);
            }
            return;
        }
        Job job = jobOpt.get();
        if (job.getStatus().isTerminal() || job.getStatus() == JobStatus.CANCELLED) {
            log.debug("Job {} is already {}, skipping dispatch", job.getId(), job.getStatus());
            return;
        }

        List<WorkerSnapshot> eligible = workerRegistry.eligibleWorkers();
        if (eligible.isEmpty()) {
            reportStarvation(job.getId());
            jobQueue.enqueueDelayed(queuedJob, Duration.ofMillis(properties.requeue().noWorkerDelayMs()));
            return;
        }
        starvedSince.set(0L);

        SchedulingStrategy strategy = strategyFactory.resolve(job.getSchedulingStrategy());
        Optional<WorkerSnapshot> selected = strategy.selectWorker(
                new SchedulableJob(job.getId(), job.getPriority()), eligible);
        if (selected.isEmpty()) {
            jobQueue.enqueueDelayed(queuedJob, Duration.ofMillis(properties.requeue().noWorkerDelayMs()));
            return;
        }

        WorkerSnapshot workerSnapshot = selected.get();
        JobExecution execution = createExecution(job, workerSnapshot);
        JobStatus previousStatus = job.getStatus();
        assignJob(job, workerSnapshot, previousStatus);

        JobExecutionRequest request = new JobExecutionRequest(
                job.getId(), execution.getExecutionId(), execution.getAttemptNumber(),
                job.getDockerImage(), job.getDockerTag(), job.getPayload(), job.getCorrelationId(),
                properties.execution().defaultTimeoutSeconds());

        ExecutionAckResponse ack = workerClient.dispatch(workerSnapshot, request);
        if (ack.accepted()) {
            workerRegistry.incrementLoad(workerSnapshot.workerId());
            log.info("Job {} dispatched to worker {} as execution {}", job.getId(), workerSnapshot.workerId(), execution.getExecutionId());
        } else {
            handleDispatchFailure(job, execution, queuedJob, ack.reason());
        }
    }

    private JobExecution createExecution(Job job, WorkerSnapshot workerSnapshot) {
        Worker workerRef = workerRepository.getReferenceById(workerSnapshot.workerId());
        int attemptNumber = (int) jobExecutionRepository.countByJobId(job.getId()) + 1;
        JobExecution execution = JobExecution.builder()
                .job(job)
                .worker(workerRef)
                .attemptNumber(attemptNumber)
                .status(ExecutionStatus.DISPATCHED)
                .dispatchedAt(Instant.now())
                .build();
        return jobExecutionRepository.save(execution);
    }

    private void assignJob(Job job, WorkerSnapshot workerSnapshot, JobStatus previousStatus) {
        Worker workerRef = workerRepository.getReferenceById(workerSnapshot.workerId());
        job.setStatus(JobStatus.ASSIGNED);
        job.setAssignedWorker(workerRef);
        jobRepository.save(job);
        jobHistoryRepository.save(JobHistory.builder()
                .job(job)
                .previousStatus(previousStatus)
                .newStatus(JobStatus.ASSIGNED)
                .reason("Dispatched to worker " + workerSnapshot.workerId())
                .build());
    }

    private void handleDispatchFailure(Job job, JobExecution execution, QueuedJob queuedJob, String reason) {
        execution.setStatus(ExecutionStatus.DISPATCH_FAILED);
        execution.setFailureReason(reason);
        execution.setCompletedAt(Instant.now());
        jobExecutionRepository.save(execution);

        job.setStatus(JobStatus.QUEUED);
        job.setAssignedWorker(null);
        jobRepository.save(job);
        jobHistoryRepository.save(JobHistory.builder()
                .job(job)
                .previousStatus(JobStatus.ASSIGNED)
                .newStatus(JobStatus.QUEUED)
                .reason("Dispatch failed: " + reason)
                .build());

        log.warn("Dispatch of job {} failed ({}), requeueing", job.getId(), reason);
        jobQueue.enqueueDelayed(queuedJob, Duration.ofMillis(properties.requeue().dispatchFailedDelayMs()));
    }
}
