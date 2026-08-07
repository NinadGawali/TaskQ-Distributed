package com.taskq.scheduler.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Time-series resource utilization sample for a worker (CPU/mem/disk/containers), feeding the
 * dashboard charts on the Worker Details page. See docs/03-database-design.md.
 */
@Entity
@Table(name = "worker_metrics")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorkerMetrics {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false, nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private Worker worker;

    @Column(name = "cpu_usage_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal cpuUsagePct;

    @Column(name = "memory_usage_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal memoryUsagePct;

    @Column(name = "disk_usage_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal diskUsagePct;

    @Column(name = "running_containers", nullable = false)
    private int runningContainers;

    @Column(name = "available_capacity", nullable = false)
    private int availableCapacity;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    @PrePersist
    void onCreate() {
        if (recordedAt == null) {
            recordedAt = Instant.now();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof WorkerMetrics other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
