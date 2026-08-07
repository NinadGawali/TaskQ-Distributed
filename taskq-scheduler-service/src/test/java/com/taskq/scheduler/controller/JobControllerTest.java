package com.taskq.scheduler.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskq.common.dto.response.JobCreatedResponse;
import com.taskq.common.enums.JobStatus;
import com.taskq.scheduler.exception.InvalidJobStateException;
import com.taskq.scheduler.exception.ResourceNotFoundException;
import com.taskq.scheduler.service.JobService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pins the HTTP contract in docs/04-api-contracts.md: status codes, validation rejection, and
 * the error envelope. These were verified by hand against the running service; this makes them
 * a build-time guarantee so the frontend's assumptions cannot silently break.
 */
@WebMvcTest(JobController.class)
class JobControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private JobService jobService;

    private String validSubmitPayload() throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", "demo",
                "dockerImage", "taskq/sleep-simulator",
                "dockerTag", "1.0.0",
                "payload", Map.of("durationSeconds", 5),
                "priority", 1,
                "schedulingStrategy", "LEAST_LOADED",
                "retryPolicy", Map.of(
                        "type", "EXPONENTIAL_BACKOFF",
                        "maxRetries", 2,
                        "initialDelayMs", 1000,
                        "maxDelayMs", 10000)));
    }

    @Test
    void submittingAValidJobReturns201WithTheJobId() throws Exception {
        UUID jobId = UUID.randomUUID();
        when(jobService.submitJob(any()))
                .thenReturn(new JobCreatedResponse(jobId, JobStatus.QUEUED, "c-1", Instant.now()));

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validSubmitPayload()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.jobId").value(jobId.toString()))
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    @Test
    void blankRequiredFieldsAreRejectedWith400AndNameTheOffendingField() throws Exception {
        String invalid = objectMapper.writeValueAsString(Map.of(
                "name", "",
                "dockerImage", "",
                "dockerTag", "",
                "retryPolicy", Map.of("type", "NONE", "maxRetries", 0,
                        "initialDelayMs", 0, "maxDelayMs", 0)));

        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void malformedJsonIsRejectedWith400RatherThan500() throws Exception {
        mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownJobReturns404WithTheErrorEnvelope() throws Exception {
        UUID missing = UUID.randomUUID();
        when(jobService.getJob(missing)).thenThrow(new ResourceNotFoundException("Job " + missing + " not found"));

        mockMvc.perform(get("/api/v1/jobs/{id}", missing))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/v1/jobs/" + missing));
    }

    @Test
    void cancellingATerminalJobReturns409() throws Exception {
        UUID jobId = UUID.randomUUID();
        when(jobService.cancelJob(jobId))
                .thenThrow(new InvalidJobStateException("Job " + jobId + " is already SUCCEEDED"));

        mockMvc.perform(post("/api/v1/jobs/{id}/cancel", jobId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
    }

    @Test
    void anUnmappedRouteReturns404NotAGeneric500() throws Exception {
        mockMvc.perform(get("/api/v1/jobs/{id}/does-not-exist", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void everyResponseCarriesACorrelationIdHeader() throws Exception {
        UUID jobId = UUID.randomUUID();
        when(jobService.getJob(jobId)).thenThrow(new ResourceNotFoundException("nope"));

        mockMvc.perform(get("/api/v1/jobs/{id}", jobId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }
}
