package com.taskq.scheduler.worker;

import com.taskq.common.dto.request.JobExecutionRequest;
import com.taskq.common.dto.response.ExecutionAckResponse;
import com.taskq.scheduler.registry.WorkerSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * REST implementation of {@link WorkerClient} — the V1 transport per the project's "no gRPC
 * yet" constraint (docs/00-overview.md). Dispatch failures (timeout, connection refused,
 * non-2xx) are converted into a rejected {@link ExecutionAckResponse} rather than propagated
 * as exceptions, so {@code JobDispatcher} has one uniform branch to handle regardless of
 * whether the worker actively rejected the job or was simply unreachable.
 */
@Component
public class RestWorkerClient implements WorkerClient {

    private static final Logger log = LoggerFactory.getLogger(RestWorkerClient.class);

    private final RestClient restClient;

    public RestWorkerClient(RestClient.Builder builder) {
        this.restClient = builder.build();
    }

    @Override
    public ExecutionAckResponse dispatch(WorkerSnapshot worker, JobExecutionRequest request) {
        try {
            ExecutionAckResponse response = restClient.post()
                    .uri("http://{host}:{port}/worker/api/v1/execute", worker.host(), worker.port())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ExecutionAckResponse.class);
            return response != null ? response : ExecutionAckResponse.rejected(worker.workerId(), "EMPTY_RESPONSE");
        } catch (RestClientException e) {
            log.warn("Dispatch to worker {} ({}:{}) failed: {}", worker.workerId(), worker.host(), worker.port(), e.getMessage());
            return ExecutionAckResponse.rejected(worker.workerId(), "UNREACHABLE: " + e.getMessage());
        }
    }

    @Override
    public void cancel(WorkerSnapshot worker, String executionId) {
        try {
            restClient.post()
                    .uri("http://{host}:{port}/worker/api/v1/executions/{executionId}/cancel",
                            worker.host(), worker.port(), executionId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Cancel of execution {} on worker {} failed: {}", executionId, worker.workerId(), e.getMessage());
        }
    }
}
