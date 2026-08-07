package com.taskq.scheduler.service;

import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.JobHistory;
import com.taskq.scheduler.entity.RetryHistory;
import com.taskq.scheduler.queue.JobQueuePublisher;
import com.taskq.scheduler.queue.QueuedJob;
import com.taskq.scheduler.repository.JobHistoryRepository;
import com.taskq.scheduler.repository.JobRepository;
import com.taskq.scheduler.repository.RetryHistoryRepository;
import com.taskq.scheduler.util.BackoffCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Decides retry-or-fail for a failed/orphaned execution and records why. See
 * docs/05-sequence-flows.md (Retry Flow, and Failure Recovery Flow 5a for the ORPHANED path
 * that also funnels through here).
 */
@Service
public class RetryService {

    private static final Logger log = LoggerFactory.getLogger(RetryService.class);

    private final JobRepository jobRepository;
    private final JobHistoryRepository jobHistoryRepository;
    private final RetryHistoryRepository retryHistoryRepository;
    private final JobQueuePublisher jobQueuePublisher;

    public RetryService(JobRepository jobRepository, JobHistoryRepository jobHistoryRepository,
                         RetryHistoryRepository retryHistoryRepository, JobQueuePublisher jobQueuePublisher) {
        this.jobRepository = jobRepository;
        this.jobHistoryRepository = jobHistoryRepository;
        this.retryHistoryRepository = retryHistoryRepository;
        this.jobQueuePublisher = jobQueuePublisher;
    }

    @Transactional
    public void evaluate(Job job, JobExecution failedExecution, long attemptsSoFar) {
        JobStatus previousStatus = job.getStatus();

        if (attemptsSoFar <= job.getMaxRetries()) {
            long delayMs = BackoffCalculator.computeDelayMs(
                    job.getRetryPolicyType(), (int) attemptsSoFar, job.getRetryInitialDelayMs(), job.getRetryMaxDelayMs());

            retryHistoryRepository.save(RetryHistory.builder()
                    .job(job)
                    .previousExecution(failedExecution)
                    .attemptNumber((int) attemptsSoFar + 1)
                    .failureReason(failedExecution.getFailureReason())
                    .backoffDelayMs(delayMs)
                    .build());

            job.setStatus(JobStatus.RETRYING);
            job.setAssignedWorker(null);
            jobRepository.save(job);
            jobHistoryRepository.save(JobHistory.builder()
                    .job(job).previousStatus(previousStatus).newStatus(JobStatus.RETRYING)
                    .reason("Retry " + (attemptsSoFar + 1) + "/" + (job.getMaxRetries() + 1) + " scheduled after " + delayMs + "ms")
                    .build());

            // After-commit for the same reason as submission: the RETRYING status update and
            // retry_history row must be visible before the engine can act on the re-queued ID.
            jobQueuePublisher.publishDelayed(
                    QueuedJob.readyNow(job.getId(), job.getPriority()), Duration.ofMillis(delayMs));
            log.info("Job {} scheduled for retry #{} in {}ms", job.getId(), attemptsSoFar + 1, delayMs);
        } else {
            job.setStatus(JobStatus.FAILED);
            job.setCompletedAt(Instant.now());
            job.setLastExitCode(failedExecution.getExitCode());
            jobRepository.save(job);
            jobHistoryRepository.save(JobHistory.builder()
                    .job(job).previousStatus(previousStatus).newStatus(JobStatus.FAILED)
                    .reason("Max retries exhausted (" + (job.getMaxRetries() + 1) + " attempts)")
                    .build());
            log.info("Job {} FAILED permanently after {} attempts", job.getId(), attemptsSoFar);
        }
    }
}
