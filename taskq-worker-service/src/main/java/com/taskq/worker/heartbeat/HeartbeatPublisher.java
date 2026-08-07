package com.taskq.worker.heartbeat;

import com.taskq.common.dto.request.HeartbeatRequest;
import com.taskq.worker.concurrency.ExecutionLoadTracker;
import com.taskq.worker.config.WorkerProperties;
import com.taskq.worker.registration.WorkerIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Fires every 5s (docs/05-sequence-flows.md, Heartbeat Flow). Does nothing until
 * {@link WorkerIdentity#isRegistered()} — a worker that hasn't registered has no
 * {@code workerId} to heartbeat against.
 */
@Component
public class HeartbeatPublisher {

    private static final Logger log = LoggerFactory.getLogger(HeartbeatPublisher.class);

    private final RestClient restClient;
    private final WorkerProperties properties;
    private final WorkerIdentity identity;
    private final ResourceMonitor resourceMonitor;
    private final ExecutionLoadTracker loadTracker;

    public HeartbeatPublisher(RestClient.Builder builder, WorkerProperties properties, WorkerIdentity identity,
                               ResourceMonitor resourceMonitor, ExecutionLoadTracker loadTracker) {
        this.restClient = builder.build();
        this.properties = properties;
        this.identity = identity;
        this.resourceMonitor = resourceMonitor;
        this.loadTracker = loadTracker;
    }

    @Scheduled(fixedDelayString = "${taskq.worker.heartbeat.interval-ms:5000}")
    public void publish() {
        if (!identity.isRegistered()) {
            return;
        }
        ResourceSnapshot snapshot = resourceMonitor.sample();
        int currentLoad = loadTracker.current();
        int availableCapacity = Math.max(0, properties.maxConcurrency() - currentLoad);

        HeartbeatRequest request = new HeartbeatRequest(
                currentLoad, currentLoad, snapshot.cpuUsagePct(), snapshot.memoryUsagePct(),
                snapshot.diskUsagePct(), availableCapacity);

        try {
            restClient.post()
                    .uri(properties.schedulerUrl() + "/api/v1/workers/{workerId}/heartbeats", identity.getWorkerId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Heartbeat failed: {}", e.getMessage());
        }
    }
}
