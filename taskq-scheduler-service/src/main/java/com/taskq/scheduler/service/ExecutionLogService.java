package com.taskq.scheduler.service;

import com.taskq.common.dto.response.LogEntryResponse;
import com.taskq.scheduler.entity.ExecutionLog;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.repository.ExecutionLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Owns capture and retrieval of container output.
 *
 * <p>Kept separate from {@code JobService} because log volume and log queries have nothing to
 * do with the job lifecycle — the scheduling path must not slow down or fail because of
 * logging concerns (docs/02-low-level-design.md, layering rules).
 */
@Service
public class ExecutionLogService {

    /**
     * Container output arrives as one blob per callback and can be large. It is split into
     * bounded chunks (on line boundaries, so no line is ever cut in half) rather than stored
     * as a single row: this keeps individual rows small enough to page through and avoids a
     * multi-megabyte TEXT value for a chatty long-running job. See docs/03-database-design.md.
     */
    private static final int MAX_CHUNK_CHARS = 4000;

    /** Markers that promote a chunk to ERROR. Best-effort — see {@link #inferLevel}. */
    private static final List<String> ERROR_MARKERS =
            List.of("ERROR", "SEVERE", "EXCEPTION", "FAILED", "FATAL", "TRACEBACK");

    private static final List<String> WARN_MARKERS = List.of("WARN", "WARNING");

    private final ExecutionLogRepository executionLogRepository;

    public ExecutionLogService(ExecutionLogRepository executionLogRepository) {
        this.executionLogRepository = executionLogRepository;
    }

    /**
     * Persists the output reported for one execution attempt. Callers are already inside the
     * callback transaction.
     */
    @Transactional
    public void capture(JobExecution execution, String logs) {
        if (logs == null || logs.isBlank()) {
            return;
        }
        Instant now = Instant.now();
        List<ExecutionLog> chunks = new ArrayList<>();
        for (String chunk : splitIntoChunks(logs)) {
            chunks.add(ExecutionLog.builder()
                    .jobExecution(execution)
                    .logChunk(chunk)
                    .logLevel(inferLevel(chunk))
                    .loggedAt(now)
                    .build());
        }
        executionLogRepository.saveAll(chunks);
    }

    @Transactional(readOnly = true)
    public List<LogEntryResponse> logsForJob(UUID jobId) {
        return executionLogRepository.findByJobId(jobId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<LogEntryResponse> logsForExecution(UUID jobExecutionId) {
        return executionLogRepository.findByJobExecutionIdOrderByLoggedAtAsc(jobExecutionId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<LogEntryResponse> search(UUID jobId, String correlationId, String executionId,
                                          UUID workerId, String logLevel, Pageable pageable) {
        return executionLogRepository
                .search(jobId, blankToNull(correlationId), blankToNull(executionId), workerId,
                        blankToNull(logLevel), pageable)
                .map(this::toResponse);
    }

    /** Splits on line boundaries so a chunk never ends mid-line. */
    private List<String> splitIntoChunks(String logs) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String line : logs.split("\\R", -1)) {
            // A single line longer than the chunk size is hard-split; it cannot be preserved
            // whole without exceeding the bound.
            if (line.length() > MAX_CHUNK_CHARS) {
                if (current.length() > 0) {
                    chunks.add(current.toString());
                    current.setLength(0);
                }
                for (int start = 0; start < line.length(); start += MAX_CHUNK_CHARS) {
                    chunks.add(line.substring(start, Math.min(line.length(), start + MAX_CHUNK_CHARS)));
                }
                continue;
            }
            if (current.length() + line.length() + 1 > MAX_CHUNK_CHARS) {
                chunks.add(current.toString());
                current.setLength(0);
            }
            if (current.length() > 0) {
                current.append('\n');
            }
            current.append(line);
        }
        if (current.length() > 0) {
            chunks.add(current.toString());
        }
        return chunks;
    }

    /**
     * Best-effort severity. The worker captures stdout and stderr merged into a single stream
     * ({@code docker logs} with both attached), so the stream itself cannot tell us severity —
     * content markers are the only available signal. Treated as a display hint, never as
     * control flow.
     */
    private String inferLevel(String chunk) {
        String upper = chunk.toUpperCase(Locale.ROOT);
        if (ERROR_MARKERS.stream().anyMatch(upper::contains)) {
            return "ERROR";
        }
        if (WARN_MARKERS.stream().anyMatch(upper::contains)) {
            return "WARN";
        }
        return "INFO";
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    private LogEntryResponse toResponse(ExecutionLog log) {
        JobExecution execution = log.getJobExecution();
        return new LogEntryResponse(
                log.getId(),
                execution.getJob().getId(),
                execution.getJob().getName(),
                execution.getExecutionId(),
                execution.getAttemptNumber(),
                execution.getWorker() != null ? execution.getWorker().getId() : null,
                execution.getContainerId(),
                execution.getJob().getCorrelationId(),
                log.getLogLevel(),
                log.getLogChunk(),
                log.getLoggedAt());
    }
}
