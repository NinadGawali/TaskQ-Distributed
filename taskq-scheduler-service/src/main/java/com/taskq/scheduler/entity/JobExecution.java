package com.taskq.scheduler.entity;

import com.taskq.common.enums.ExecutionStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One attempt to run a {@link Job}. Retries create new rows rather than mutating an existing
 * one, which is what makes accurate history and idempotent retries possible — see
 * docs/03-database-design.md ("job_executions" rationale). {@code executionId} is the
 * idempotency key handed to the Worker on dispatch.
 */
@Entity
@Table(name = "job_executions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class JobExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private Job job;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "worker_id")
    private Worker worker;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "execution_id", nullable = false, unique = true, length = 100)
    private String executionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExecutionStatus status;

    @Column(name = "container_id", length = 100)
    private String containerId;

    @Column(name = "exit_code")
    private Integer exitCode;

    @Column(name = "dispatched_at", nullable = false)
    private Instant dispatchedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @PrePersist
    void onCreate() {
        if (dispatchedAt == null) {
            dispatchedAt = Instant.now();
        }
        if (executionId == null) {
            executionId = UUID.randomUUID().toString();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof JobExecution other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
