package com.taskq.scheduler.service;

import com.taskq.common.dto.request.HeartbeatRequest;
import com.taskq.common.dto.response.HeartbeatAckResponse;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.entity.WorkerHeartbeat;
import com.taskq.scheduler.entity.WorkerMetrics;
import com.taskq.scheduler.exception.ResourceNotFoundException;
import com.taskq.scheduler.registry.WorkerMetricsSnapshot;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.WorkerHeartbeatRepository;
import com.taskq.scheduler.repository.WorkerMetricsRepository;
import com.taskq.scheduler.repository.WorkerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Records a worker heartbeat: durable log entries (docs/03-database-design.md,
 * worker_heartbeats/worker_metrics) plus the in-memory registry update that
 * {@code SchedulingStrategy} implementations actually read from. See
 * docs/05-sequence-flows.md (Heartbeat Flow).
 */
@Service
public class HeartbeatService {

    private static final Logger log = LoggerFactory.getLogger(HeartbeatService.class);

    private final WorkerRepository workerRepository;
    private final WorkerHeartbeatRepository heartbeatRepository;
    private final WorkerMetricsRepository metricsRepository;
    private final WorkerRegistry workerRegistry;

    public HeartbeatService(WorkerRepository workerRepository, WorkerHeartbeatRepository heartbeatRepository,
                             WorkerMetricsRepository metricsRepository, WorkerRegistry workerRegistry) {
        this.workerRepository = workerRepository;
        this.heartbeatRepository = heartbeatRepository;
        this.metricsRepository = metricsRepository;
        this.workerRegistry = workerRegistry;
    }

    @Transactional
    public HeartbeatAckResponse recordHeartbeat(UUID workerId, HeartbeatRequest request) {
        Worker worker = workerRepository.findById(workerId)
                .orElseThrow(() -> new ResourceNotFoundException("Worker " + workerId + " not found"));

        Instant now = Instant.now();
        worker.setCurrentLoad(request.currentLoad());
        worker.setStatus(WorkerStatus.ONLINE);
        worker.setLastHeartbeatAt(now);
        workerRepository.save(worker);

        heartbeatRepository.save(WorkerHeartbeat.builder()
                .worker(worker)
                .receivedAt(now)
                .currentLoad(request.currentLoad())
                .runningContainers(request.runningContainers())
                .statusAtBeat(WorkerStatus.ONLINE)
                .build());

        metricsRepository.save(WorkerMetrics.builder()
                .worker(worker)
                .cpuUsagePct(BigDecimal.valueOf(request.cpuUsagePct()))
                .memoryUsagePct(BigDecimal.valueOf(request.memoryUsagePct()))
                .diskUsagePct(BigDecimal.valueOf(request.diskUsagePct()))
                .runningContainers(request.runningContainers())
                .availableCapacity(request.availableCapacity())
                .recordedAt(now)
                .build());

        // Re-admit a worker the in-memory registry doesn't know about. This is the normal
        // path after a Scheduler restart: the registry is a rebuildable projection of the
        // durable workers table (docs/05-sequence-flows.md, Scheduler Restart flow), and a
        // worker only self-registers once at ITS OWN startup — so without this, a restarted
        // Scheduler would ignore heartbeats forever, never repopulate eligibleWorkers(), and
        // stall every queued job indefinitely. A live heartbeat is proof the worker is alive.
        if (workerRegistry.find(workerId).isEmpty()) {
            workerRegistry.register(WorkerSnapshot.builder()
                    .workerId(worker.getId())
                    .host(worker.getHost())
                    .port(worker.getPort())
                    .status(WorkerStatus.ONLINE)
                    .maxConcurrency(worker.getMaxConcurrency())
                    .currentLoad(request.currentLoad())
                    .lastHeartbeatAt(now)
                    .build());
            log.info("Re-admitted worker {} into the registry from heartbeat (not previously known)", workerId);
        }

        workerRegistry.updateHeartbeat(workerId, new WorkerMetricsSnapshot(
                request.currentLoad(), request.runningContainers(), request.cpuUsagePct(),
                request.memoryUsagePct(), request.diskUsagePct(), request.availableCapacity()));

        return new HeartbeatAckResponse(true, now);
    }
}
