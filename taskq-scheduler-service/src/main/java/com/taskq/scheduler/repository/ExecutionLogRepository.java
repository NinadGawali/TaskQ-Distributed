package com.taskq.scheduler.repository;

import com.taskq.scheduler.entity.ExecutionLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ExecutionLogRepository extends JpaRepository<ExecutionLog, Long> {

    List<ExecutionLog> findByJobExecutionIdOrderByLoggedAtAsc(UUID jobExecutionId);

    /** All chunks for a job across every attempt, oldest first — the job detail log viewer. */
    @Query("""
            SELECT l FROM ExecutionLog l
            JOIN l.jobExecution e
            WHERE e.job.id = :jobId
            ORDER BY e.attemptNumber ASC, l.loggedAt ASC, l.id ASC
            """)
    List<ExecutionLog> findByJobId(@Param("jobId") UUID jobId);

    /**
     * Cross-cutting log search. Every filter is optional; a null one is ignored, so the same
     * query serves "everything recent" and a pinpoint lookup by correlation ID.
     *
     * <p>{@code JOIN FETCH} is deliberate: each row renders job name, worker and container, and
     * without it Hibernate would issue a query per row (the classic N+1) on a page of 100 logs.
     */
    @Query(value = """
            SELECT l FROM ExecutionLog l
            JOIN FETCH l.jobExecution e
            JOIN FETCH e.job j
            LEFT JOIN FETCH e.worker w
            WHERE (:jobId IS NULL OR j.id = :jobId)
              AND (:correlationId IS NULL OR j.correlationId = :correlationId)
              AND (:executionId IS NULL OR e.executionId = :executionId)
              AND (:workerId IS NULL OR w.id = :workerId)
              AND (:logLevel IS NULL OR l.logLevel = :logLevel)
            ORDER BY l.loggedAt DESC, l.id DESC
            """,
            countQuery = """
                    SELECT count(l) FROM ExecutionLog l
                    JOIN l.jobExecution e
                    JOIN e.job j
                    LEFT JOIN e.worker w
                    WHERE (:jobId IS NULL OR j.id = :jobId)
                      AND (:correlationId IS NULL OR j.correlationId = :correlationId)
                      AND (:executionId IS NULL OR e.executionId = :executionId)
                      AND (:workerId IS NULL OR w.id = :workerId)
                      AND (:logLevel IS NULL OR l.logLevel = :logLevel)
                    """)
    Page<ExecutionLog> search(@Param("jobId") UUID jobId,
                              @Param("correlationId") String correlationId,
                              @Param("executionId") String executionId,
                              @Param("workerId") UUID workerId,
                              @Param("logLevel") String logLevel,
                              Pageable pageable);
}
