package com.taskq.scheduler.service;

import com.taskq.common.dto.request.HeartbeatRequest;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.entity.Worker;
import com.taskq.scheduler.registry.InMemoryWorkerRegistry;
import com.taskq.scheduler.registry.WorkerRegistry;
import com.taskq.scheduler.registry.WorkerSnapshot;
import com.taskq.scheduler.repository.WorkerHeartbeatRepository;
import com.taskq.scheduler.repository.WorkerMetricsRepository;
import com.taskq.scheduler.repository.WorkerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HeartbeatServiceTest {

    @Mock private WorkerRepository workerRepository;
    @Mock private WorkerHeartbeatRepository heartbeatRepository;
    @Mock private WorkerMetricsRepository metricsRepository;

    private WorkerRegistry workerRegistry;
    private HeartbeatService heartbeatService;

    private final UUID workerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        workerRegistry = new InMemoryWorkerRegistry();
        heartbeatService = new HeartbeatService(workerRepository, heartbeatRepository, metricsRepository, workerRegistry);
    }

    private Worker persistedWorker() {
        Worker worker = new Worker();
        worker.setId(workerId);
        worker.setName("worker-1");
        worker.setHost("worker");
        worker.setPort(8081);
        worker.setStatus(WorkerStatus.ONLINE);
        worker.setMaxConcurrency(4);
        worker.setCurrentLoad(0);
        worker.setRegisteredAt(Instant.now());
        return worker;
    }

    private HeartbeatRequest heartbeat(int currentLoad) {
        return new HeartbeatRequest(currentLoad, currentLoad, 10.0, 20.0, 30.0, 4 - currentLoad);
    }

    /**
     * Regression test for the scheduler-restart stall: the in-memory registry starts empty on
     * restart, and a worker only self-registers at its own startup — so an incoming heartbeat
     * from a worker the registry has never seen MUST re-admit it. Before the fix, heartbeats
     * were silently dropped, eligibleWorkers() stayed empty forever, and every queued job
     * stalled indefinitely. See docs/05-sequence-flows.md (Scheduler Restart flow).
     */
    @Test
    void heartbeatFromUnknownWorkerReAdmitsItIntoRegistry() {
        when(workerRepository.findById(workerId)).thenReturn(Optional.of(persistedWorker()));
        when(workerRepository.save(any(Worker.class))).thenAnswer(inv -> inv.getArgument(0));
        assertThat(workerRegistry.eligibleWorkers()).isEmpty();

        heartbeatService.recordHeartbeat(workerId, heartbeat(0));

        assertThat(workerRegistry.eligibleWorkers())
                .extracting(WorkerSnapshot::workerId)
                .containsExactly(workerId);
    }

    @Test
    void heartbeatUpdatesLoadForAlreadyKnownWorker() {
        when(workerRepository.findById(workerId)).thenReturn(Optional.of(persistedWorker()));
        when(workerRepository.save(any(Worker.class))).thenAnswer(inv -> inv.getArgument(0));
        workerRegistry.register(WorkerSnapshot.builder()
                .workerId(workerId).host("worker").port(8081).status(WorkerStatus.ONLINE)
                .maxConcurrency(4).currentLoad(0).lastHeartbeatAt(Instant.now()).build());

        heartbeatService.recordHeartbeat(workerId, heartbeat(3));

        assertThat(workerRegistry.find(workerId)).isPresent().get()
                .extracting(WorkerSnapshot::currentLoad).isEqualTo(3);
    }

    @Test
    void heartbeatAcknowledgesSuccessfully() {
        when(workerRepository.findById(workerId)).thenReturn(Optional.of(persistedWorker()));
        when(workerRepository.save(any(Worker.class))).thenAnswer(inv -> inv.getArgument(0));

        var ack = heartbeatService.recordHeartbeat(workerId, heartbeat(1));

        assertThat(ack.acknowledged()).isTrue();
        assertThat(ack.serverTime()).isNotNull();
    }
}
