package com.taskq.scheduler.repository;

import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.entity.Worker;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkerRepository extends JpaRepository<Worker, UUID> {

    List<Worker> findByStatus(WorkerStatus status);

    Optional<Worker> findByHostAndPort(String host, int port);
}
