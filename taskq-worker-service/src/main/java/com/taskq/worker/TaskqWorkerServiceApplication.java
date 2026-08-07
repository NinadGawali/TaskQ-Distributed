package com.taskq.worker;

import com.taskq.worker.config.WorkerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for the Worker service (the data plane). Registers with the Scheduler, sends
 * heartbeats, and executes Docker containers — never makes a scheduling decision. See
 * docs/01-high-level-design.md.
 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(WorkerProperties.class)
public class TaskqWorkerServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(TaskqWorkerServiceApplication.class, args);
    }
}
