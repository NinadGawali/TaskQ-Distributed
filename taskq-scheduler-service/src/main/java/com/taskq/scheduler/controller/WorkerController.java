package com.taskq.scheduler.controller;

import com.taskq.common.dto.request.HeartbeatRequest;
import com.taskq.common.dto.request.WorkerRegistrationRequest;
import com.taskq.common.dto.response.HeartbeatAckResponse;
import com.taskq.common.dto.response.WorkerRegistrationResponse;
import com.taskq.common.dto.response.WorkerResponse;
import com.taskq.scheduler.service.HeartbeatService;
import com.taskq.scheduler.service.WorkerRegistrationService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** See docs/04-api-contracts.md (Workers). */
@RestController
@RequestMapping("/api/v1/workers")
public class WorkerController {

    private final WorkerRegistrationService registrationService;
    private final HeartbeatService heartbeatService;

    public WorkerController(WorkerRegistrationService registrationService, HeartbeatService heartbeatService) {
        this.registrationService = registrationService;
        this.heartbeatService = heartbeatService;
    }

    @PostMapping("/register")
    public ResponseEntity<WorkerRegistrationResponse> register(@Valid @RequestBody WorkerRegistrationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(registrationService.register(request));
    }

    @PostMapping("/{workerId}/heartbeats")
    public HeartbeatAckResponse heartbeat(@PathVariable UUID workerId, @Valid @RequestBody HeartbeatRequest request) {
        return heartbeatService.recordHeartbeat(workerId, request);
    }

    @GetMapping
    public Page<WorkerResponse> listWorkers(Pageable pageable) {
        return registrationService.listWorkers(pageable);
    }

    @GetMapping("/{workerId}")
    public WorkerResponse getWorker(@PathVariable UUID workerId) {
        return registrationService.getWorker(workerId);
    }
}
