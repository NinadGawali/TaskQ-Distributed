package com.taskq.worker.controller;

import com.taskq.common.dto.request.JobExecutionRequest;
import com.taskq.common.dto.response.ExecutionAckResponse;
import com.taskq.worker.registration.WorkerIdentity;
import com.taskq.worker.service.ExecutionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** See docs/04-api-contracts.md (Worker Service API). */
@RestController
@RequestMapping("/worker/api/v1")
public class ExecutionController {

    private final ExecutionService executionService;
    private final WorkerIdentity identity;

    public ExecutionController(ExecutionService executionService, WorkerIdentity identity) {
        this.executionService = executionService;
        this.identity = identity;
    }

    @PostMapping("/execute")
    public ResponseEntity<ExecutionAckResponse> execute(@Valid @RequestBody JobExecutionRequest request) {
        if (!identity.isRegistered()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ExecutionAckResponse.rejected(null, "NOT_REGISTERED"));
        }
        return ResponseEntity.ok(executionService.submit(request));
    }

    @PostMapping("/executions/{executionId}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable String executionId) {
        executionService.cancel(executionId);
        return ResponseEntity.ok().build();
    }
}
