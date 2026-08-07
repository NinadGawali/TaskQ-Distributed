package com.taskq.worker.service;

import com.taskq.common.dto.request.ExecutionCallbackRequest;
import com.taskq.worker.config.WorkerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Template Method: fixed skeleton (build payload -> attach correlation header -> POST with
 * retry) with one varying step ({@link #buildPayload()} — which status is being reported).
 * Avoids duplicating the HTTP-call scaffolding across RUNNING/SUCCEEDED/FAILED/CANCELLED
 * callbacks. See docs/02-low-level-design.md (design patterns) and docs/04-api-contracts.md
 * (Execution Callbacks).
 */
public abstract class AbstractExecutionCallbackHandler {

    private static final Logger log = LoggerFactory.getLogger(AbstractExecutionCallbackHandler.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MS = 500;

    private final RestClient restClient;
    private final WorkerProperties properties;
    private final String correlationId;

    protected AbstractExecutionCallbackHandler(RestClient restClient, WorkerProperties properties, String correlationId) {
        this.restClient = restClient;
        this.properties = properties;
        this.correlationId = correlationId;
    }

    protected abstract ExecutionCallbackRequest buildPayload();

    public final void send(UUID jobId, String executionId) {
        ExecutionCallbackRequest payload = buildPayload();
        int attempt = 0;
        while (attempt < MAX_ATTEMPTS) {
            attempt++;
            try {
                restClient.post()
                        .uri(properties.schedulerUrl() + "/api/v1/jobs/{jobId}/executions/{executionId}/callback",
                                jobId, executionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Correlation-Id", correlationId)
                        .body(payload)
                        .retrieve()
                        .toBodilessEntity();
                return;
            } catch (RestClientException e) {
                log.warn("Callback attempt {}/{} failed for execution {} (status={}): {}",
                        attempt, MAX_ATTEMPTS, executionId, payload.status(), e.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    sleep(RETRY_DELAY_MS * attempt);
                }
            }
        }
        log.error("Giving up on {} callback for execution {} after {} attempts",
                payload.status(), executionId, MAX_ATTEMPTS);
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
