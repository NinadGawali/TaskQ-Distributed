package com.taskq.scheduler.repository;

import com.taskq.scheduler.entity.RetryHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RetryHistoryRepository extends JpaRepository<RetryHistory, Long> {

    List<RetryHistory> findByJobIdOrderByRetriedAtAsc(UUID jobId);
}
