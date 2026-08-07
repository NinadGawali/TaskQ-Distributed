package com.taskq.scheduler.service;

import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.JobStatus;
import com.taskq.common.enums.RetryPolicyType;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.RetryHistory;
import com.taskq.scheduler.queue.JobQueuePublisher;
import com.taskq.scheduler.queue.QueuedJob;
import com.taskq.scheduler.repository.JobHistoryRepository;
import com.taskq.scheduler.repository.JobRepository;
import com.taskq.scheduler.repository.RetryHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The retry decision: schedule another attempt with backoff, or stop. Getting the boundary
 * wrong means either a job that never runs again or one that retries forever.
 */
@ExtendWith(MockitoExtension.class)
class RetryServiceTest {

    @Mock private JobRepository jobRepository;
    @Mock private JobHistoryRepository jobHistoryRepository;
    @Mock private RetryHistoryRepository retryHistoryRepository;
    @Mock private JobQueuePublisher jobQueuePublisher;

    @InjectMocks private RetryService retryService;

    private Job jobWithMaxRetries(int maxRetries) {
        return Job.builder()
                .id(UUID.randomUUID()).name("failing-job").priority(1)
                .status(JobStatus.RUNNING)
                .maxRetries(maxRetries)
                .retryPolicyType(RetryPolicyType.EXPONENTIAL_BACKOFF)
                .retryInitialDelayMs(1000).retryMaxDelayMs(30000)
                .correlationId("c-test")
                .build();
    }

    private JobExecution failedExecution(Job job) {
        return JobExecution.builder()
                .id(UUID.randomUUID()).job(job).attemptNumber(1)
                .status(ExecutionStatus.FAILED).exitCode(1)
                .failureReason("Container exited with code 1")
                .build();
    }

    @Test
    void schedulesARetryWhileAttemptsRemain() {
        Job job = jobWithMaxRetries(3);

        retryService.evaluate(job, failedExecution(job), 1);

        assertThat(job.getStatus()).isEqualTo(JobStatus.RETRYING);
        verify(jobQueuePublisher).publishDelayed(any(QueuedJob.class), any(Duration.class));
        verify(retryHistoryRepository).save(any(RetryHistory.class));
    }

    @Test
    void recordsTheComputedBackoffSoThePolicyIsAuditable() {
        Job job = jobWithMaxRetries(3);

        retryService.evaluate(job, failedExecution(job), 2);

        ArgumentCaptor<RetryHistory> history = ArgumentCaptor.forClass(RetryHistory.class);
        verify(retryHistoryRepository).save(history.capture());
        // Attempt 2 of exponential backoff from 1000ms is ~2000ms, +/- 20% jitter.
        assertThat(history.getValue().getBackoffDelayMs()).isBetween(1600L, 2400L);
        assertThat(history.getValue().getAttemptNumber()).isEqualTo(3);
    }

    @Test
    void failsPermanentlyOnceRetriesAreExhausted() {
        Job job = jobWithMaxRetries(2);

        // maxRetries=2 means 3 attempts total; the 3rd failure is terminal.
        retryService.evaluate(job, failedExecution(job), 3);

        assertThat(job.getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(job.getCompletedAt()).isNotNull();
        verify(jobQueuePublisher, never()).publishDelayed(any(), any());
    }

    @Test
    void aJobWithNoRetriesFailsOnItsFirstFailure() {
        Job job = jobWithMaxRetries(0);

        retryService.evaluate(job, failedExecution(job), 1);

        assertThat(job.getStatus()).isEqualTo(JobStatus.FAILED);
        verify(jobQueuePublisher, never()).publishDelayed(any(), any());
    }

    @Test
    void clearsTheWorkerAssignmentWhenRetrying() {
        Job job = jobWithMaxRetries(3);

        retryService.evaluate(job, failedExecution(job), 1);

        // Must not stay pinned to the worker that just failed it — the next tick re-selects.
        assertThat(job.getAssignedWorker()).isNull();
    }
}
