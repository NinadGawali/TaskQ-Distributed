package com.taskq.scheduler.service;

import com.taskq.common.dto.request.WorkerRegistrationRequest;
import com.taskq.common.dto.response.WorkerRegistrationResponse;
import com.taskq.common.dto.response.WorkerResponse;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.exception.ResourceNotFoundException;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.WorkerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Handles worker self-registration (docs/05-sequence-flows.md, Worker Registration Flow) and
 * re-registration/reconciliation after a worker restart (docs/05-sequence-flows.md, 5c).
 */
@Service
public class WorkerRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(WorkerRegistrationService.class);

    /** Fixed per spec: "Workers should send heartbeats every 5 seconds." */
    private static final int HEARTBEAT_INTERVAL_SECONDS = 5;

    private final WorkerRepository workerRepository;
    private final WorkerRegistry workerRegistry;

    public WorkerRegistrationService(WorkerRepository workerRepository, WorkerRegistry workerRegistry) {
        this.workerRepository = workerRepository;
        this.workerRegistry = workerRegistry;
    }

    @Transactional
    public WorkerRegistrationResponse register(WorkerRegistrationRequest request) {
        Worker worker = workerRepository.findByHostAndPort(request.host(), request.port())
                .orElseGet(Worker::new);

        worker.setName(request.name());
        worker.setHost(request.host());
        worker.setPort(request.port());
        worker.setMaxConcurrency(request.maxConcurrency());
        worker.setVersion(request.version());
        worker.setStatus(WorkerStatus.ONLINE);
        worker.setCurrentLoad(0); // fresh process on (re)registration; real load reconciled by its first heartbeat
        if (worker.getRegisteredAt() == null) {
            worker.setRegisteredAt(Instant.now());
        }
        worker.setLastHeartbeatAt(Instant.now());
        worker = workerRepository.save(worker);

        workerRegistry.register(WorkerSnapshot.builder()
                .workerId(worker.getId())
                .host(worker.getHost())
                .port(worker.getPort())
                .status(WorkerStatus.ONLINE)
                .maxConcurrency(worker.getMaxConcurrency())
                .currentLoad(0)
                .lastHeartbeatAt(Instant.now())
                .build());

        log.info("Worker {} ({}:{}) registered", worker.getId(), worker.getHost(), worker.getPort());
        return new WorkerRegistrationResponse(worker.getId(), WorkerStatus.ONLINE, HEARTBEAT_INTERVAL_SECONDS);
    }

    @Transactional(readOnly = true)
    public WorkerResponse getWorker(UUID workerId) {
        return toResponse(workerRepository.findById(workerId)
                .orElseThrow(() -> new ResourceNotFoundException("Worker " + workerId + " not found")));
    }

    @Transactional(readOnly = true)
    public Page<WorkerResponse> listWorkers(Pageable pageable) {
        return workerRepository.findAll(pageable).map(this::toResponse);
    }

    private WorkerResponse toResponse(Worker worker) {
        return new WorkerResponse(worker.getId(), worker.getName(), worker.getHost(), worker.getPort(),
                worker.getStatus(), worker.getMaxConcurrency(), worker.getCurrentLoad(),
                worker.getRegisteredAt(), worker.getLastHeartbeatAt(), worker.getVersion());
    }
}
