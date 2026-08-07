package com.taskq.scheduler.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;

/**
 * One row per retry attempt — records WHY a retry was triggered and the computed backoff
 * delay, proving/debugging the exponential-backoff policy. See docs/03-database-design.md and
 * docs/05-sequence-flows.md (Retry Flow).
 */
@Entity
@Table(name = "retry_history")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetryHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false, nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private Job job;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_execution_id")
    private JobExecution previousExecution;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Column(name = "backoff_delay_ms", nullable = false)
    private long backoffDelayMs;

    @Column(name = "retried_at", nullable = false)
    private Instant retriedAt;

    @PrePersist
    void onCreate() {
        if (retriedAt == null) {
            retriedAt = Instant.now();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof RetryHistory other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
