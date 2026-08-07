package com.taskq.scheduler.scheduler;

import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.config.SchedulerProperties;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.JobExecutionRepository;
import com.taskq.scheduler.repository.WorkerRepository;
import com.taskq.scheduler.service.RetryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Independent sweep — deliberately its own {@code @Scheduled} method rather than something
 * triggered inline by heartbeat processing, so a burst of heartbeats never delays the offline
 * sweep and vice versa. See docs/05-sequence-flows.md (Heartbeat Flow) and
 * docs/05-sequence-flows.md (Failure Recovery Flow 5a, Worker Crash Mid-Execution).
 */
@Component
public class WorkerHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(WorkerHealthMonitor.class);

    private final WorkerRegistry workerRegistry;
    private final WorkerRepository workerRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final RetryService retryService;
    private final SchedulerProperties properties;

    public WorkerHealthMonitor(WorkerRegistry workerRegistry, WorkerRepository workerRepository,
                                JobExecutionRepository jobExecutionRepository, RetryService retryService,
                                SchedulerProperties properties) {
        this.workerRegistry = workerRegistry;
        this.workerRepository = workerRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.retryService = retryService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${taskq.scheduler.heartbeat.health-sweep-interval-ms:5000}")
    public void sweep() {
        Duration timeout = Duration.ofSeconds(properties.heartbeat().timeoutSeconds());
        List<WorkerSnapshot> stale = workerRegistry.staleWorkers(timeout);
        for (WorkerSnapshot worker : stale) {
            markOfflineAndOrphanExecutions(worker.workerId());
        }
    }

    @Transactional
    void markOfflineAndOrphanExecutions(java.util.UUID workerId) {
        workerRegistry.markOffline(workerId);
        workerRepository.findById(workerId).ifPresent(worker -> {
            worker.setStatus(WorkerStatus.OFFLINE);
            workerRepository.save(worker);
        });
        log.warn("Worker {} missed heartbeat timeout, marked OFFLINE", workerId);

        List<JobExecution> orphaned = jobExecutionRepository.findByWorkerIdAndStatusIn(
                workerId, List.of(ExecutionStatus.DISPATCHED, ExecutionStatus.RUNNING));

        for (JobExecution execution : orphaned) {
            execution.setStatus(ExecutionStatus.ORPHANED);
            execution.setFailureReason("Worker went offline mid-execution");
            execution.setCompletedAt(Instant.now());
            jobExecutionRepository.save(execution);

            long attemptsSoFar = jobExecutionRepository.countByJobId(execution.getJob().getId());
            retryService.evaluate(execution.getJob(), execution, attemptsSoFar);
        }
    }
}
