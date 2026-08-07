package com.taskq.common.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/** Sent by a Worker on startup. See docs/05-sequence-flows.md (Worker Registration Flow). */
public record WorkerRegistrationRequest(
        @NotBlank String name,
        @NotBlank String host,
        @Positive int port,
        @Min(1) int maxConcurrency,
        @NotBlank String version
) {
}
