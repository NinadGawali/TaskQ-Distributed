package com.taskq.scheduler.repository;

import com.taskq.scheduler.entity.WorkerMetrics;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WorkerMetricsRepository extends JpaRepository<WorkerMetrics, Long> {

    List<WorkerMetrics> findByWorkerIdAndRecordedAtBetweenOrderByRecordedAtAsc(
            UUID workerId, Instant from, Instant to);

    List<WorkerMetrics> findTop1ByWorkerIdOrderByRecordedAtDesc(UUID workerId);
}
