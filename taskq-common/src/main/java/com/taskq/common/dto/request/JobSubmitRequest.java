package com.taskq.common.dto.request;

import com.taskq.common.enums.SchedulingStrategyType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** Client-facing job submission payload. See docs/04-api-contracts.md (POST /api/v1/jobs). */
public record JobSubmitRequest(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 2000) String description,
        @NotBlank @Size(max = 255) String dockerImage,
        @NotBlank @Size(max = 100) String dockerTag,
        Map<String, Object> payload,
        @Min(0) int priority,
        SchedulingStrategyType schedulingStrategy,
        @Valid @NotNull RetryPolicyRequest retryPolicy
) {
}
