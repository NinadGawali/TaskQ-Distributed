package com.taskq.scheduler.repository;

import com.taskq.common.enums.ExecutionStatus;
import com.taskq.scheduler.entity.JobExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JobExecutionRepository extends JpaRepository<JobExecution, UUID> {

    List<JobExecution> findByJobIdOrderByAttemptNumberAsc(UUID jobId);

    List<JobExecution> findByWorkerIdAndStatusIn(UUID workerId, List<ExecutionStatus> statuses);

    long countByJobId(UUID jobId);

    Optional<JobExecution> findByExecutionId(String executionId);
}
