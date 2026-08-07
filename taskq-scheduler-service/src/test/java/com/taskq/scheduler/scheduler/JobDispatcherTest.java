package com.taskq.scheduler.scheduler;

import com.taskq.common.dto.response.ExecutionAckResponse;
import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.JobStatus;
import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.config.SchedulerProperties;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.queue.JobQueue;
import com.taskq.scheduler.queue.QueuedJob;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.JobExecutionRepository;
import com.taskq.scheduler.repository.JobHistoryRepository;
import com.taskq.scheduler.repository.JobRepository;
import com.taskq.scheduler.repository.WorkerRepository;
import com.taskq.scheduler.strategy.LeastLoadedStrategy;
import com.taskq.scheduler.strategy.SchedulingStrategyFactory;
import com.taskq.scheduler.worker.WorkerClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers every branch of one scheduling tick (docs/05-sequence-flows.md, Scheduling &
 * Execution Flow). These branches are where jobs get lost if they are wrong — two production
 * stalls in this project traced back to exactly these paths.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobDispatcherTest {

    @Mock private JobRepository jobRepository;
    @Mock private WorkerRepository workerRepository;
    @Mock private JobExecutionRepository jobExecutionRepository;
    @Mock private JobHistoryRepository jobHistoryRepository;
    @Mock private JobQueue jobQueue;
    @Mock private WorkerRegistry workerRegistry;
    @Mock private WorkerClient workerClient;

    private JobDispatcher dispatcher;

    private final UUID jobId = UUID.randomUUID();
    private final UUID workerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        SchedulerProperties properties = new SchedulerProperties(
                new SchedulerProperties.Heartbeat(15, 5000),
                new SchedulerProperties.Engine(200),
                SchedulingStrategyType.LEAST_LOADED,
                new SchedulerProperties.Queue("in-memory"),
                new SchedulerProperties.WorkerClient(2000, 5000),
                new SchedulerProperties.Execution(60),
                new SchedulerProperties.Requeue(1000, 500),
                new SchedulerProperties.Retry(3, 2000, 30000));

        SchedulingStrategyFactory factory =
                new SchedulingStrategyFactory(List.of(new LeastLoadedStrategy()), properties);

        dispatcher = new JobDispatcher(jobRepository, workerRepository, jobExecutionRepository,
                jobHistoryRepository, jobQueue, workerRegistry, factory, workerClient, properties);

        when(jobExecutionRepository.save(any(JobExecution.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(workerRepository.getReferenceById(any(UUID.class))).thenAnswer(invocation -> {
            Worker worker = new Worker();
            worker.setId(invocation.getArgument(0));
            return worker;
        });
    }

    private Job queuedJobEntity() {
        Job job = Job.builder()
                .id(jobId).name("test").dockerImage("taskq/sleep-simulator").dockerTag("1.0.0")
                .priority(1).status(JobStatus.QUEUED).correlationId("c-test")
                .schedulingStrategy(SchedulingStrategyType.LEAST_LOADED)
                .build();
        return job;
    }

    private WorkerSnapshot onlineWorker() {
        return WorkerSnapshot.builder()
                .workerId(workerId).host("10.0.2.5").port(8081).status(WorkerStatus.ONLINE)
                .maxConcurrency(4).currentLoad(0).build();
    }

    @Test
    void dispatchesQueuedJobToAnEligibleWorker() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(queuedJobEntity()));
        when(workerRegistry.eligibleWorkers()).thenReturn(List.of(onlineWorker()));
        when(workerClient.dispatch(any(), any())).thenReturn(ExecutionAckResponse.accepted(workerId));

        dispatcher.dispatch(QueuedJob.readyNow(jobId, 1));

        verify(workerClient).dispatch(any(), any());
        verify(workerRegistry).incrementLoad(workerId);

        ArgumentCaptor<Job> saved = ArgumentCaptor.forClass(Job.class);
        verify(jobRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(JobStatus.ASSIGNED);
    }

    @Test
    void requeuesWhenNoWorkersAreEligible() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(queuedJobEntity()));
        when(workerRegistry.eligibleWorkers()).thenReturn(List.of());

        dispatcher.dispatch(QueuedJob.readyNow(jobId, 1));

        verify(jobQueue).enqueueDelayed(any(QueuedJob.class), any(Duration.class));
        verify(workerClient, never()).dispatch(any(), any());
    }

    /**
     * A worker can reject at capacity even though the registry believed it had room (two ticks
     * racing). The job must go back on the queue, not be lost.
     */
    @Test
    void requeuesAndMarksExecutionFailedWhenTheWorkerRejects() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(queuedJobEntity()));
        when(workerRegistry.eligibleWorkers()).thenReturn(List.of(onlineWorker()));
        when(workerClient.dispatch(any(), any()))
                .thenReturn(ExecutionAckResponse.rejected(workerId, "AT_CAPACITY"));

        dispatcher.dispatch(QueuedJob.readyNow(jobId, 1));

        verify(jobQueue).enqueueDelayed(any(QueuedJob.class), any(Duration.class));
        verify(workerRegistry, never()).incrementLoad(any());

        ArgumentCaptor<JobExecution> execution = ArgumentCaptor.forClass(JobExecution.class);
        verify(jobExecutionRepository, org.mockito.Mockito.atLeastOnce()).save(execution.capture());
        assertThat(execution.getAllValues())
                .extracting(JobExecution::getStatus)
                .contains(ExecutionStatus.DISPATCH_FAILED);
    }

    @Test
    void skipsJobsThatAreAlreadyTerminal() {
        Job cancelled = queuedJobEntity();
        cancelled.setStatus(JobStatus.CANCELLED);
        when(jobRepository.findById(jobId)).thenReturn(Optional.of(cancelled));

        dispatcher.dispatch(QueuedJob.readyNow(jobId, 1));

        verify(workerClient, never()).dispatch(any(), any());
        verify(jobQueue, never()).enqueueDelayed(any(), any());
    }

    /**
     * Regression guard for the submit-then-vanish race: a job that is momentarily invisible
     * (published before its transaction committed) must be retried, never dropped. Dropping it
     * is what previously left jobs stuck in QUEUED forever with an empty queue.
     */
    @Test
    void requeuesRatherThanDroppingAJobThatIsNotFoundYet() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.empty());

        dispatcher.dispatch(QueuedJob.readyNow(jobId, 1));

        ArgumentCaptor<QueuedJob> requeued = ArgumentCaptor.forClass(QueuedJob.class);
        verify(jobQueue).enqueueDelayed(requeued.capture(), any(Duration.class));
        assertThat(requeued.getValue().lookupMisses()).isEqualTo(1);
    }

    @Test
    void givesUpOnAJobThatStaysMissingAfterRepeatedAttempts() {
        when(jobRepository.findById(jobId)).thenReturn(Optional.empty());

        // Already exhausted the allowance — this attempt must stop the cycle rather than loop.
        dispatcher.dispatch(new QueuedJob(jobId, 1, java.time.Instant.EPOCH, 5));

        verify(jobQueue, never()).enqueueDelayed(any(), any());
    }
}
