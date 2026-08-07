package com.taskq.scheduler;

import com.taskq.scheduler.config.SchedulerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for the Scheduler service (the control plane). See docs/01-high-level-design.md.
 * {@link EnableScheduling} backs the SchedulerEngine dispatch loop and WorkerHealthMonitor sweep.
 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(SchedulerProperties.class)
public class TaskqSchedulerServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(TaskqSchedulerServiceApplication.class, args);
    }
}
