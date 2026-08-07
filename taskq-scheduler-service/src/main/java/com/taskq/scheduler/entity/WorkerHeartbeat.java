package com.taskq.scheduler.entity;

import com.taskq.common.enums.WorkerStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;

/**
 * Append-only log of every heartbeat received. Kept separate from {@link WorkerMetrics}
 * because heartbeats are the liveness/coordination signal (drives the OFFLINE timeout),
 * while metrics are the monitoring/dashboard signal — see docs/03-database-design.md.
 */
@Entity
@Table(name = "worker_heartbeats")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorkerHeartbeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false, nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private Worker worker;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "current_load", nullable = false)
    private int currentLoad;

    @Column(name = "running_containers", nullable = false)
    private int runningContainers;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_at_beat", nullable = false, length = 20)
    private WorkerStatus statusAtBeat;

    @PrePersist
    void onCreate() {
        if (receivedAt == null) {
            receivedAt = Instant.now();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof WorkerHeartbeat other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
