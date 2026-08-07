package com.taskq.scheduler.service;

import com.taskq.common.dto.response.DashboardResponse;
import com.taskq.common.enums.JobStatus;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.config.SchedulerProperties;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.entity.WorkerMetrics;
import com.taskq.scheduler.queue.JobQueue;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.repository.JobHistoryRepository;
import com.taskq.scheduler.repository.JobRepository;
import com.taskq.scheduler.repository.RetryHistoryRepository;
import com.taskq.scheduler.repository.WorkerMetricsRepository;
import com.taskq.scheduler.repository.WorkerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Assembles the single aggregate payload the dashboard landing page polls
 * (docs/04-api-contracts.md, docs/10-frontend-design.md). Read-only: it never mutates
 * scheduling state, so a slow or failing dashboard can never affect job execution.
 */
@Service
public class DashboardService {

    private final JobRepository jobRepository;
    private final JobHistoryRepository jobHistoryRepository;
    private final RetryHistoryRepository retryHistoryRepository;
    private final WorkerRepository workerRepository;
    private final WorkerMetricsRepository workerMetricsRepository;
    private final WorkerRegistry workerRegistry;
    private final JobQueue jobQueue;
    private final SchedulerProperties properties;

    public DashboardService(JobRepository jobRepository, JobHistoryRepository jobHistoryRepository,
                             RetryHistoryRepository retryHistoryRepository, WorkerRepository workerRepository,
                             WorkerMetricsRepository workerMetricsRepository, WorkerRegistry workerRegistry,
                             JobQueue jobQueue, SchedulerProperties properties) {
        this.jobRepository = jobRepository;
        this.jobHistoryRepository = jobHistoryRepository;
        this.retryHistoryRepository = retryHistoryRepository;
        this.workerRepository = workerRepository;
        this.workerMetricsRepository = workerMetricsRepository;
        this.workerRegistry = workerRegistry;
        this.jobQueue = jobQueue;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public DashboardResponse build() {
        long queued = jobRepository.countByStatus(JobStatus.QUEUED);
        long assigned = jobRepository.countByStatus(JobStatus.ASSIGNED);
        long running = jobRepository.countByStatus(JobStatus.RUNNING);
        long retrying = jobRepository.countByStatus(JobStatus.RETRYING);
        long succeeded = jobRepository.countByStatus(JobStatus.SUCCEEDED);
        long failed = jobRepository.countByStatus(JobStatus.FAILED);
        long cancelled = jobRepository.countByStatus(JobStatus.CANCELLED);
        long total = queued + assigned + running + retrying + succeeded + failed + cancelled;

        // Rates are over completed work only — counting in-flight jobs as "not yet successful"
        // would make the success rate drift down purely because jobs are currently running.
        long finished = succeeded + failed;
        double successRate = finished == 0 ? 0.0 : round(100.0 * succeeded / finished);
        double failureRate = finished == 0 ? 0.0 : round(100.0 * failed / finished);

        List<Worker> workers = workerRepository.findAll();
        long online = workers.stream().filter(w -> w.getStatus() == WorkerStatus.ONLINE).count();
        long offline = workers.size() - online;
        int totalCapacity = workers.stream().filter(w -> w.getStatus() == WorkerStatus.ONLINE)
                .mapToInt(Worker::getMaxConcurrency).sum();
        int usedCapacity = workers.stream().filter(w -> w.getStatus() == WorkerStatus.ONLINE)
                .mapToInt(Worker::getCurrentLoad).sum();
        double utilization = totalCapacity == 0 ? 0.0 : round(100.0 * usedCapacity / totalCapacity);

        DashboardResponse.Workers workerSummary = new DashboardResponse.Workers(
                online, offline, usedCapacity, utilization, latestResourceAverages(workers));

        List<DashboardResponse.ActivityItem> activity = jobHistoryRepository.findTop20ByOrderByOccurredAtDesc()
                .stream()
                .map(h -> new DashboardResponse.ActivityItem(
                        h.getJob().getId().toString(),
                        h.getJob().getName(),
                        h.getNewStatus().name(),
                        h.getReason(),
                        h.getOccurredAt().toString()))
                .toList();

        Double avgExecution = jobRepository.findAverageExecutionDurationMs();
        Double avgWait = jobRepository.findAverageQueueWaitMs();

        return new DashboardResponse(
                new DashboardResponse.Totals(queued, assigned, running, retrying, succeeded, failed, cancelled, total),
                jobQueue.size(),
                workerSummary,
                successRate,
                failureRate,
                avgExecution == null ? null : avgExecution.longValue(),
                avgWait == null ? null : avgWait.longValue(),
                properties.defaultStrategy(),
                retryHistoryRepository.count(),
                activity);
    }

    /** Averages the most recent metrics sample from each ONLINE worker. */
    private Map<String, Double> latestResourceAverages(List<Worker> workers) {
        List<WorkerMetrics> latest = workers.stream()
                .filter(w -> w.getStatus() == WorkerStatus.ONLINE)
                .flatMap(w -> workerMetricsRepository.findTop1ByWorkerIdOrderByRecordedAtDesc(w.getId()).stream())
                .toList();

        Map<String, Double> averages = new LinkedHashMap<>();
        if (latest.isEmpty()) {
            averages.put("cpuUsagePct", 0.0);
            averages.put("memoryUsagePct", 0.0);
            averages.put("diskUsagePct", 0.0);
            return averages;
        }
        averages.put("cpuUsagePct", round(latest.stream()
                .mapToDouble(m -> m.getCpuUsagePct().doubleValue()).average().orElse(0)));
        averages.put("memoryUsagePct", round(latest.stream()
                .mapToDouble(m -> m.getMemoryUsagePct().doubleValue()).average().orElse(0)));
        averages.put("diskUsagePct", round(latest.stream()
                .mapToDouble(m -> m.getDiskUsagePct().doubleValue()).average().orElse(0)));
        return averages;
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
