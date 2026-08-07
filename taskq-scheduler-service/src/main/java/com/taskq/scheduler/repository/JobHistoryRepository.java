package com.taskq.scheduler.repository;

import com.taskq.scheduler.entity.JobHistory;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JobHistoryRepository extends JpaRepository<JobHistory, Long> {

    List<JobHistory> findByJobIdOrderByOccurredAtAsc(UUID jobId);

    /** Backs the dashboard's Recent Activity feed. */
    @EntityGraph(attributePaths = "job")
    List<JobHistory> findTop20ByOrderByOccurredAtDesc();
}
