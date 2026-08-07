package com.taskq.worker.registration;

import com.taskq.common.dto.request.WorkerRegistrationRequest;
import com.taskq.common.dto.response.WorkerRegistrationResponse;
import com.taskq.worker.config.WorkerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Registers with the Scheduler on startup with capped exponential backoff (1s, 2s, 4s, ...
 * up to a configured max) — see docs/05-sequence-flows.md (Worker Registration Flow). Runs
 * synchronously on the {@link ApplicationReadyEvent} thread so nothing else in the worker
 * (heartbeats, execution acceptance) proceeds until registration succeeds.
 */
@Component
public class SchedulerRegistrationClient {

    private static final Logger log = LoggerFactory.getLogger(SchedulerRegistrationClient.class);

    private final RestClient restClient;
    private final WorkerProperties properties;
    private final WorkerIdentity identity;

    public SchedulerRegistrationClient(RestClient.Builder builder, WorkerProperties properties, WorkerIdentity identity) {
        this.restClient = builder.build();
        this.properties = properties;
        this.identity = identity;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void registerWithRetry() {
        long delayMs = properties.registration().initialBackoffMs();
        while (!identity.isRegistered()) {
            try {
                WorkerRegistrationRequest request = new WorkerRegistrationRequest(
                        properties.name(), properties.host(), properties.port(),
                        properties.maxConcurrency(), properties.version());

                WorkerRegistrationResponse response = restClient.post()
                        .uri(properties.schedulerUrl() + "/api/v1/workers/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .retrieve()
                        .body(WorkerRegistrationResponse.class);

                if (response != null) {
                    identity.assign(response.workerId(), response.heartbeatIntervalSeconds());
                    log.info("Registered with Scheduler as worker {}", response.workerId());
                    return;
                }
            } catch (RestClientException e) {
                log.warn("Registration with Scheduler failed, retrying in {}ms: {}", delayMs, e.getMessage());
            }

            sleep(delayMs);
            delayMs = Math.min(delayMs * 2, properties.registration().maxBackoffMs());
        }
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
