package com.taskq.scheduler.repository;

import com.taskq.scheduler.entity.WorkerHeartbeat;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkerHeartbeatRepository extends JpaRepository<WorkerHeartbeat, Long> {

    List<WorkerHeartbeat> findTop50ByWorkerIdOrderByReceivedAtDesc(UUID workerId);
}
