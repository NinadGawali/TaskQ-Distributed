package com.taskq.worker.concurrency;

import com.taskq.worker.config.WorkerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded thread pool sized exactly to {@code taskq.worker.max-concurrency} — this, combined
 * with {@link ExecutionLoadTracker}'s accept-time check, is what makes "Workers should support
 * concurrent execution using ExecutorService. Concurrency should be configurable." concrete.
 */
@Configuration
public class ExecutionPoolConfig {

    @Bean
    public ExecutorService jobExecutorService(WorkerProperties properties) {
        ThreadFactory threadFactory = new ThreadFactory() {
            private final AtomicInteger count = new AtomicInteger(1);

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "job-exec-" + count.getAndIncrement());
                t.setDaemon(true);
                return t;
            }
        };
        return Executors.newFixedThreadPool(properties.maxConcurrency(), threadFactory);
    }
}
