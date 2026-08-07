package com.taskq.scheduler.repository;

import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.entity.Job;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

/**
 * {@code JpaSpecificationExecutor} backs the Jobs list page's search/filter/sort combination
 * (docs/10-frontend-design.md) without needing a hand-written query per filter combination.
 */
public interface JobRepository extends JpaRepository<Job, UUID>, JpaSpecificationExecutor<Job> {

    List<Job> findByStatusIn(List<JobStatus> statuses);

    Page<Job> findByStatus(JobStatus status, Pageable pageable);

    List<Job> findByAssignedWorkerId(UUID workerId);

    long countByStatus(JobStatus status);

    @Query("SELECT AVG(j.executionDurationMs) FROM Job j WHERE j.executionDurationMs IS NOT NULL")
    Double findAverageExecutionDurationMs();

    /**
     * Average time a job spent waiting between submission and first execution start.
     * Native because the interval arithmetic (and EXTRACT EPOCH) has no portable JPQL form.
     */
    @Query(value = "SELECT AVG(EXTRACT(EPOCH FROM (started_at - created_at)) * 1000) "
            + "FROM jobs WHERE started_at IS NOT NULL", nativeQuery = true)
    Double findAverageQueueWaitMs();
}
