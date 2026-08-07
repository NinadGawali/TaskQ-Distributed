package com.taskq.scheduler.controller;

import com.taskq.common.dto.request.ExecutionCallbackRequest;
import com.taskq.common.dto.request.JobSubmitRequest;
import com.taskq.common.dto.response.JobCreatedResponse;
import com.taskq.common.dto.response.JobExecutionResponse;
import com.taskq.common.dto.response.JobHistoryResponse;
import com.taskq.common.dto.response.JobResponse;
import com.taskq.common.dto.response.JobSummaryResponse;
import com.taskq.common.dto.response.LogEntryResponse;
import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.service.JobService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Client-facing job endpoints plus the Worker->Scheduler execution callback. Thin by design —
 * every method is a one-line delegation to {@link JobService}; see docs/04-api-contracts.md.
 */
@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @PostMapping
    public ResponseEntity<JobCreatedResponse> submitJob(@Valid @RequestBody JobSubmitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(jobService.submitJob(request));
    }

    @GetMapping
    public Page<JobSummaryResponse> listJobs(@RequestParam(required = false) JobStatus status,
                                              @RequestParam(required = false) String search,
                                              Pageable pageable) {
        return jobService.listJobs(status, search, pageable);
    }

    @GetMapping("/{jobId}")
    public JobResponse getJob(@PathVariable UUID jobId) {
        return jobService.getJob(jobId);
    }

    @GetMapping("/{jobId}/executions")
    public List<JobExecutionResponse> getExecutions(@PathVariable UUID jobId) {
        return jobService.getExecutions(jobId);
    }

    @GetMapping("/{jobId}/history")
    public List<JobHistoryResponse> getHistory(@PathVariable UUID jobId) {
        return jobService.getHistory(jobId);
    }

    /** Container output for a job — every attempt in order, or one attempt via ?executionId=. */
    @GetMapping("/{jobId}/logs")
    public List<LogEntryResponse> getLogs(@PathVariable UUID jobId,
                                           @RequestParam(required = false) UUID executionId) {
        return jobService.getLogs(jobId, executionId);
    }

    @PostMapping("/{jobId}/cancel")
    public JobResponse cancelJob(@PathVariable UUID jobId) {
        return jobService.cancelJob(jobId);
    }

    @PostMapping("/{jobId}/executions/{executionId}/callback")
    @ResponseStatus(HttpStatus.OK)
    public void executionCallback(@PathVariable UUID jobId, @PathVariable String executionId,
                                   @Valid @RequestBody ExecutionCallbackRequest callback) {
        jobService.handleExecutionCallback(jobId, executionId, callback);
    }
}
