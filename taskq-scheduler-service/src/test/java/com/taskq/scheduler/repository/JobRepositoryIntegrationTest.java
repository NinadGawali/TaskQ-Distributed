package com.taskq.scheduler.repository;

import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.JobStatus;
import com.taskq.common.enums.RetryPolicyType;
import com.taskq.common.enums.WorkerStatus;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import com.taskq.scheduler.entity.JobHistory;
import com.taskq.scheduler.entity.Worker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against a real PostgreSQL via Testcontainers rather than H2, deliberately: the schema
 * uses {@code jsonb}, {@code TIMESTAMPTZ} and Flyway migrations that H2 would either reject or
 * silently emulate differently. This is also what proves the Flyway migration in
 * V1__init_schema.sql actually matches the JPA entities — Hibernate runs with
 * ddl-auto=validate, so a drift between the two fails this test at startup.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class JobRepositoryIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("taskq")
            .withUsername("taskq")
            .withPassword("taskq");

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired private JobRepository jobRepository;
    @Autowired private WorkerRepository workerRepository;
    @Autowired private JobExecutionRepository jobExecutionRepository;
    @Autowired private JobHistoryRepository jobHistoryRepository;

    private Job persistJob(JobStatus status, int priority) {
        return jobRepository.save(Job.builder()
                .name("job-" + UUID.randomUUID())
                .dockerImage("taskq/sleep-simulator").dockerTag("1.0.0")
                .payload(Map.of("durationSeconds", 5, "nested", Map.of("a", 1)))
                .priority(priority)
                .status(status)
                .maxRetries(2)
                .retryPolicyType(RetryPolicyType.EXPONENTIAL_BACKOFF)
                .retryInitialDelayMs(1000).retryMaxDelayMs(30000)
                .correlationId("c-" + UUID.randomUUID())
                .createdAt(Instant.now())
                .build());
    }

    private Worker persistWorker() {
        Worker worker = new Worker();
        worker.setName("worker-1");
        worker.setHost("10.0.2." + (int) (Math.random() * 250 + 1));
        worker.setPort(8081);
        worker.setStatus(WorkerStatus.ONLINE);
        worker.setMaxConcurrency(4);
        worker.setCurrentLoad(0);
        worker.setRegisteredAt(Instant.now());
        return workerRepository.save(worker);
    }

    /** Round-trips a nested map through the jsonb column — H2 could not prove this. */
    @Test
    void persistsAndReadsBackAJsonbPayload() {
        Job saved = persistJob(JobStatus.QUEUED, 1);

        Job loaded = jobRepository.findById(saved.getId()).orElseThrow();

        assertThat(loaded.getPayload()).containsEntry("durationSeconds", 5);
        assertThat(loaded.getPayload().get("nested")).isInstanceOf(Map.class);
    }

    @Test
    void findsPendingJobsForTheStartupQueueRestore() {
        persistJob(JobStatus.QUEUED, 1);
        persistJob(JobStatus.RETRYING, 1);
        persistJob(JobStatus.SUCCEEDED, 1);

        List<Job> pending = jobRepository.findByStatusIn(List.of(JobStatus.QUEUED, JobStatus.RETRYING));

        assertThat(pending).hasSize(2)
                .extracting(Job::getStatus)
                .containsExactlyInAnyOrder(JobStatus.QUEUED, JobStatus.RETRYING);
    }

    @Test
    void countsByStatusForTheDashboard() {
        persistJob(JobStatus.SUCCEEDED, 1);
        persistJob(JobStatus.SUCCEEDED, 1);
        persistJob(JobStatus.FAILED, 1);

        assertThat(jobRepository.countByStatus(JobStatus.SUCCEEDED)).isEqualTo(2);
        assertThat(jobRepository.countByStatus(JobStatus.FAILED)).isEqualTo(1);
    }

    @Test
    void findsJobsAssignedToAWorkerSoTheyCanBeRequeuedWhenItGoesOffline() {
        Worker worker = persistWorker();
        Job job = persistJob(JobStatus.RUNNING, 1);
        job.setAssignedWorker(worker);
        jobRepository.save(job);

        assertThat(jobRepository.findByAssignedWorkerId(worker.getId()))
                .extracting(Job::getId)
                .containsExactly(job.getId());
    }

    @Test
    void executionsAreOrderedByAttemptSoTheRetryChainReadsCorrectly() {
        Job job = persistJob(JobStatus.FAILED, 1);
        Worker worker = persistWorker();

        for (int attempt = 1; attempt <= 3; attempt++) {
            jobExecutionRepository.save(JobExecution.builder()
                    .job(job).worker(worker).attemptNumber(attempt)
                    .executionId(UUID.randomUUID().toString())
                    .status(ExecutionStatus.FAILED).exitCode(1)
                    .dispatchedAt(Instant.now())
                    .build());
        }

        assertThat(jobExecutionRepository.findByJobIdOrderByAttemptNumberAsc(job.getId()))
                .extracting(JobExecution::getAttemptNumber)
                .containsExactly(1, 2, 3);
        assertThat(jobExecutionRepository.countByJobId(job.getId())).isEqualTo(3);
    }

    /** The unique constraint on execution_id is what makes duplicate dispatch detectable. */
    @Test
    void findsAnExecutionByItsIdempotencyKey() {
        Job job = persistJob(JobStatus.RUNNING, 1);
        String executionId = UUID.randomUUID().toString();

        jobExecutionRepository.save(JobExecution.builder()
                .job(job).attemptNumber(1).executionId(executionId)
                .status(ExecutionStatus.DISPATCHED).dispatchedAt(Instant.now())
                .build());

        assertThat(jobExecutionRepository.findByExecutionId(executionId)).isPresent();
        assertThat(jobExecutionRepository.findByExecutionId("no-such-id")).isEmpty();
    }

    @Test
    void historyIsReturnedInChronologicalOrderForTheJobTimeline() {
        Job job = persistJob(JobStatus.SUCCEEDED, 1);

        jobHistoryRepository.save(JobHistory.builder().job(job)
                .previousStatus(null).newStatus(JobStatus.QUEUED)
                .reason("submitted").occurredAt(Instant.now().minusSeconds(30)).build());
        jobHistoryRepository.save(JobHistory.builder().job(job)
                .previousStatus(JobStatus.QUEUED).newStatus(JobStatus.RUNNING)
                .reason("running").occurredAt(Instant.now().minusSeconds(20)).build());
        jobHistoryRepository.save(JobHistory.builder().job(job)
                .previousStatus(JobStatus.RUNNING).newStatus(JobStatus.SUCCEEDED)
                .reason("done").occurredAt(Instant.now()).build());

        assertThat(jobHistoryRepository.findByJobIdOrderByOccurredAtAsc(job.getId()))
                .extracting(JobHistory::getNewStatus)
                .containsExactly(JobStatus.QUEUED, JobStatus.RUNNING, JobStatus.SUCCEEDED);
    }

    /** Backs the dashboard's average-execution-time tile. */
    @Test
    void averagesExecutionDurationAcrossCompletedJobsOnly() {
        Job fast = persistJob(JobStatus.SUCCEEDED, 1);
        fast.setExecutionDurationMs(1000L);
        jobRepository.save(fast);

        Job slow = persistJob(JobStatus.SUCCEEDED, 1);
        slow.setExecutionDurationMs(3000L);
        jobRepository.save(slow);

        persistJob(JobStatus.QUEUED, 1); // no duration yet — must not drag the average down

        assertThat(jobRepository.findAverageExecutionDurationMs()).isEqualTo(2000.0);
    }
}
