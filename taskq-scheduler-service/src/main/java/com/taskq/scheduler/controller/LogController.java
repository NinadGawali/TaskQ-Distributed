package com.taskq.scheduler.controller;

import com.taskq.common.dto.response.LogEntryResponse;
import com.taskq.scheduler.service.ExecutionLogService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Cross-cutting log search — the "find everything for correlation X" path from
 * docs/00-overview.md (Observability) and docs/04-api-contracts.md.
 */
@RestController
@RequestMapping("/api/v1/logs")
public class LogController {

    private static final int MAX_PAGE_SIZE = 200;

    private final ExecutionLogService executionLogService;

    public LogController(ExecutionLogService executionLogService) {
        this.executionLogService = executionLogService;
    }

    @GetMapping
    public Page<LogEntryResponse> search(
            @RequestParam(required = false) UUID jobId,
            @RequestParam(required = false) String correlationId,
            @RequestParam(required = false) String executionId,
            @RequestParam(required = false) UUID workerId,
            @RequestParam(required = false) String logLevel,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        // Ordering is fixed (newest first) inside the query, so no sort parameter is accepted
        // here — allowing arbitrary sorts would break the JOIN FETCH paging.
        return executionLogService.search(jobId, correlationId, executionId, workerId, logLevel,
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), MAX_PAGE_SIZE)));
    }
}
