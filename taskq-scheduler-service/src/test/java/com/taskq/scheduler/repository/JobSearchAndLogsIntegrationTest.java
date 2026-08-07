package com.taskq.scheduler.repository;

import com.taskq.common.enums.ExecutionStatus;
import com.taskq.common.enums.JobStatus;
import com.taskq.common.enums.RetryPolicyType;
import com.taskq.scheduler.entity.ExecutionLog;
import com.taskq.scheduler.entity.Job;
import com.taskq.scheduler.entity.JobExecution;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Search and log retrieval against real PostgreSQL. Both features are only meaningful at the
 * database level — server-side search exists precisely so results are not limited to the
 * currently loaded page, and that property cannot be demonstrated with mocks.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class JobSearchAndLogsIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("taskq").withUsername("taskq").withPassword("taskq");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired private JobRepository jobRepository;
    @Autowired private JobExecutionRepository jobExecutionRepository;
    @Autowired private ExecutionLogRepository executionLogRepository;

    private Job job(String name, String description, String image, JobStatus status) {
        return jobRepository.save(Job.builder()
                .name(name).description(description)
                .dockerImage(image).dockerTag("1.0.0")
                .priority(1).status(status)
                .maxRetries(0).retryPolicyType(RetryPolicyType.NONE)
                .retryInitialDelayMs(0).retryMaxDelayMs(0)
                .correlationId("c-" + name)
                .createdAt(Instant.now())
                .build());
    }

    // --- Server-side search ----------------------------------------------------------------

    @Test
    void searchMatchesOnName() {
        job("nightly-report", "d", "taskq/report-generator", JobStatus.SUCCEEDED);
        job("hourly-cleanup", "d", "taskq/sleep-simulator", JobStatus.SUCCEEDED);

        var results = jobRepository.findAll(
                JobSpecifications.matching(null, "nightly"), PageRequest.of(0, 20));

        assertThat(results.getContent()).extracting(Job::getName).containsExactly("nightly-report");
    }

    @Test
    void searchIsCaseInsensitiveAndMatchesDescriptionAndImage() {
        job("job-a", "Generates the QUARTERLY summary", "taskq/report-generator", JobStatus.SUCCEEDED);
        job("job-b", "unrelated", "taskq/prime-calculator", JobStatus.SUCCEEDED);

        assertThat(jobRepository.findAll(JobSpecifications.matching(null, "quarterly"), PageRequest.of(0, 20)))
                .extracting(Job::getName).containsExactly("job-a");
        assertThat(jobRepository.findAll(JobSpecifications.matching(null, "PRIME"), PageRequest.of(0, 20)))
                .extracting(Job::getName).containsExactly("job-b");
    }

    @Test
    void searchCombinesWithTheStatusFilter() {
        job("report-one", "d", "taskq/report-generator", JobStatus.SUCCEEDED);
        job("report-two", "d", "taskq/report-generator", JobStatus.FAILED);

        var results = jobRepository.findAll(
                JobSpecifications.matching(JobStatus.FAILED, "report"), PageRequest.of(0, 20));

        assertThat(results.getContent()).extracting(Job::getName).containsExactly("report-two");
    }

    /**
     * The reason this feature exists: a match on page 3 must still be found. Client-side
     * filtering of the loaded page would return nothing here and look like "no results".
     */
    @Test
    void searchFindsMatchesBeyondTheFirstPage() {
        for (int i = 0; i < 40; i++) {
            job("filler-" + i, "noise", "taskq/sleep-simulator", JobStatus.SUCCEEDED);
        }
        job("needle-job", "the one we want", "taskq/csv-processor", JobStatus.SUCCEEDED);

        var firstPage = jobRepository.findAll(
                JobSpecifications.matching(null, "needle"), PageRequest.of(0, 10));

        assertThat(firstPage.getTotalElements()).isEqualTo(1);
        assertThat(firstPage.getContent()).extracting(Job::getName).containsExactly("needle-job");
    }

    /** A literal % must not behave as a wildcard that matches every row. */
    @Test
    void searchTreatsWildcardCharactersLiterally() {
        job("plain-job", "nothing special", "taskq/sleep-simulator", JobStatus.SUCCEEDED);
        job("100%-coverage", "has a percent sign", "taskq/sleep-simulator", JobStatus.SUCCEEDED);

        var results = jobRepository.findAll(
                JobSpecifications.matching(null, "100%"), PageRequest.of(0, 20));

        assertThat(results.getContent()).extracting(Job::getName).containsExactly("100%-coverage");
    }

    @Test
    void blankSearchReturnsEverything() {
        job("a", "d", "taskq/sleep-simulator", JobStatus.SUCCEEDED);
        job("b", "d", "taskq/sleep-simulator", JobStatus.SUCCEEDED);

        assertThat(jobRepository.findAll(JobSpecifications.matching(null, "   "), PageRequest.of(0, 20))
                .getTotalElements()).isEqualTo(2);
    }

    // --- Logs ------------------------------------------------------------------------------

    private JobExecution execution(Job job, int attempt) {
        return jobExecutionRepository.save(JobExecution.builder()
                .job(job).attemptNumber(attempt).executionId(UUID.randomUUID().toString())
                .status(ExecutionStatus.SUCCEEDED).containerId("container-" + attempt)
                .dispatchedAt(Instant.now())
                .build());
    }

    private void logLine(JobExecution execution, String content, String level, Instant at) {
        executionLogRepository.save(ExecutionLog.builder()
                .jobExecution(execution).logChunk(content).logLevel(level).loggedAt(at).build());
    }

    @Test
    void logsForAJobSpanEveryAttemptInAttemptOrder() {
        Job job = job("retried", "d", "taskq/sleep-simulator", JobStatus.FAILED);
        JobExecution first = execution(job, 1);
        JobExecution second = execution(job, 2);
        logLine(second, "second attempt output", "INFO", Instant.now());
        logLine(first, "first attempt output", "INFO", Instant.now().minusSeconds(30));

        assertThat(executionLogRepository.findByJobId(job.getId()))
                .extracting(ExecutionLog::getLogChunk)
                .containsExactly("first attempt output", "second attempt output");
    }

    @Test
    void searchByCorrelationIdFindsOnlyThatJobsLogs() {
        Job target = job("target", "d", "taskq/sleep-simulator", JobStatus.SUCCEEDED);
        Job other = job("other", "d", "taskq/sleep-simulator", JobStatus.SUCCEEDED);
        logLine(execution(target, 1), "target output", "INFO", Instant.now());
        logLine(execution(other, 1), "other output", "INFO", Instant.now());

        var results = executionLogRepository.search(
                null, target.getCorrelationId(), null, null, null, PageRequest.of(0, 50));

        assertThat(results.getContent()).extracting(ExecutionLog::getLogChunk).containsExactly("target output");
    }

    @Test
    void searchByExecutionIdAndLogLevelNarrowsResults() {
        Job job = job("levels", "d", "taskq/sleep-simulator", JobStatus.FAILED);
        JobExecution exec = execution(job, 1);
        logLine(exec, "all good", "INFO", Instant.now().minusSeconds(10));
        logLine(exec, "something broke", "ERROR", Instant.now());

        assertThat(executionLogRepository.search(null, null, exec.getExecutionId(), null, null, PageRequest.of(0, 50))
                .getTotalElements()).isEqualTo(2);
        assertThat(executionLogRepository.search(null, null, null, null, "ERROR", PageRequest.of(0, 50))
                .getContent()).extracting(ExecutionLog::getLogChunk).containsExactly("something broke");
    }

    @Test
    void searchWithNoFiltersReturnsEverythingNewestFirst() {
        Job job = job("chronology", "d", "taskq/sleep-simulator", JobStatus.SUCCEEDED);
        JobExecution exec = execution(job, 1);
        logLine(exec, "older", "INFO", Instant.now().minusSeconds(60));
        logLine(exec, "newer", "INFO", Instant.now());

        assertThat(executionLogRepository.search(null, null, null, null, null, PageRequest.of(0, 50))
                .getContent())
                .extracting(ExecutionLog::getLogChunk)
                .containsExactly("newer", "older");
    }
}
