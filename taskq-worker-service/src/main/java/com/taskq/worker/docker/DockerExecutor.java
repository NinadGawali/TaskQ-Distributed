package com.taskq.worker.docker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.WaitContainerResultCallback;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.exception.DockerException;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.core.command.PullImageResultCallback;
import com.taskq.common.dto.request.JobExecutionRequest;
import com.taskq.worker.config.WorkerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The ONLY class in the worker that talks to the Docker Engine — the Adapter boundary
 * (docs/02-low-level-design.md) that lets a future {@code ContainerdExecutor} replace this
 * without touching {@code ExecutionService}. Implements the shared execution contract from
 * docs/09-docker-jobs.md: pull -> run (with resource limits + injected env vars) -> logs -> rm.
 */
@Component
public class DockerExecutor {

    private static final Logger log = LoggerFactory.getLogger(DockerExecutor.class);

    private final DockerClient dockerClient;
    private final WorkerProperties properties;
    private final ObjectMapper objectMapper;
    private final RegistryAuthenticator registryAuthenticator;

    /** executionId -> containerId, for cancel() to look up what to stop. */
    private final Map<String, String> activeContainers = new ConcurrentHashMap<>();

    public DockerExecutor(DockerClient dockerClient, WorkerProperties properties, ObjectMapper objectMapper,
                           RegistryAuthenticator registryAuthenticator) {
        this.dockerClient = dockerClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.registryAuthenticator = registryAuthenticator;
    }

    public ContainerResult execute(JobExecutionRequest request) {
        String image = resolveImageName(request.dockerImage(), request.dockerTag());
        pullImage(image);

        String containerId = createContainer(image, request);
        activeContainers.put(request.executionId(), containerId);

        Instant startedAt = Instant.now();
        boolean timedOut = false;
        int exitCode;
        try {
            dockerClient.startContainerCmd(containerId).exec();
            int timeoutSeconds = request.timeoutSeconds() > 0
                    ? request.timeoutSeconds()
                    : properties.docker().defaultExecutionTimeoutSeconds();
            exitCode = awaitCompletion(containerId, timeoutSeconds);
        } catch (RuntimeException e) {
            log.warn("Execution {} failed during run: {}", request.executionId(), e.getMessage());
            timedOut = e instanceof ExecutionTimeoutException;
            exitCode = -1;
        }

        String logs = collectLogs(containerId);
        Instant completedAt = Instant.now();
        removeContainer(containerId);
        activeContainers.remove(request.executionId());

        return new ContainerResult(containerId, exitCode, logs, startedAt, completedAt, timedOut);
    }

    public void cancel(String executionId) {
        String containerId = activeContainers.get(executionId);
        if (containerId == null) {
            log.info("Cancel requested for execution {} but no active container found (already finished?)", executionId);
            return;
        }
        try {
            dockerClient.stopContainerCmd(containerId).withTimeout(5).exec();
            log.info("Container {} for execution {} stopped on cancel request", containerId, executionId);
        } catch (DockerException e) {
            log.warn("Failed to stop container {} for execution {}: {}", containerId, executionId, e.getMessage());
        }
    }

    /**
     * Prepends the configured registry prefix so a job payload can name a portable image
     * ({@code taskq/sleep-simulator}) and still resolve to the right registry per environment
     * — empty locally, the ECR host on AWS. Baking the registry into every job payload would
     * tie job definitions to one deployment.
     *
     * <p>A payload that already carries a registry host (anything with a dot or colon before
     * the first slash, e.g. {@code ghcr.io/acme/tool}) is left untouched, so an explicit
     * fully-qualified image always wins.
     */
    String resolveImageName(String dockerImage, String dockerTag) {
        String prefix = properties.docker().registryPrefix();
        String image = dockerImage;
        if (prefix != null && !prefix.isBlank() && !hasRegistryHost(dockerImage)) {
            image = prefix.endsWith("/") ? prefix + dockerImage : prefix + "/" + dockerImage;
        }
        return image + ":" + dockerTag;
    }

    private static boolean hasRegistryHost(String dockerImage) {
        int firstSlash = dockerImage.indexOf('/');
        if (firstSlash < 0) {
            return false;
        }
        String firstSegment = dockerImage.substring(0, firstSlash);
        return firstSegment.contains(".") || firstSegment.contains(":");
    }

    private void pullImage(String image) {
        if (!properties.docker().alwaysPullImages() && imageExistsLocally(image)) {
            log.debug("Image {} already present locally, skipping registry pull", image);
            return;
        }
        try {
            var pull = dockerClient.pullImageCmd(image);
            // Private registries (ECR) need credentials on the API call itself — the daemon
            // does not consult the host's docker config for pulls driven through the API.
            registryAuthenticator.authFor(image).ifPresent(pull::withAuthConfig);
            pull.exec(new PullImageResultCallback())
                    .awaitCompletion(properties.docker().pullTimeoutSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while pulling image " + image, e);
        } catch (DockerException e) {
            throw new RuntimeException("Failed to pull image " + image + ": " + e.getMessage(), e);
        }
    }

    private boolean imageExistsLocally(String image) {
        try {
            dockerClient.inspectImageCmd(image).exec();
            return true;
        } catch (com.github.dockerjava.api.exception.NotFoundException e) {
            return false;
        }
    }

    private String createContainer(String image, JobExecutionRequest request) {
        List<String> env = new ArrayList<>(List.of(
                "JOB_ID=" + request.jobId(),
                "EXECUTION_ID=" + request.executionId(),
                "CORRELATION_ID=" + request.correlationId()
        ));
        if (request.payload() != null && !request.payload().isEmpty()) {
            env.add("PAYLOAD_JSON=" + toJson(request.payload()));
        }

        HostConfig hostConfig = HostConfig.newHostConfig()
                .withMemory(properties.docker().memoryLimitBytes())
                .withCpuPeriod(100_000L)
                .withCpuQuota((long) (properties.docker().cpuLimit() * 100_000L))
                .withAutoRemove(false);

        CreateContainerResponse response = dockerClient.createContainerCmd(image)
                .withName("taskq-exec-" + request.executionId())
                .withEnv(env)
                .withLabels(Map.of(
                        "taskq.jobId", request.jobId().toString(),
                        "taskq.executionId", request.executionId()))
                .withHostConfig(hostConfig)
                .exec();
        return response.getId();
    }

    private int awaitCompletion(String containerId, int timeoutSeconds) {
        WaitContainerResultCallback callback = dockerClient.waitContainerCmd(containerId)
                .exec(new WaitContainerResultCallback());
        try {
            return callback.awaitStatusCode(timeoutSeconds, TimeUnit.SECONDS);
        } catch (RuntimeException e) {
            log.warn("Container {} exceeded {}s timeout, killing", containerId, timeoutSeconds);
            try {
                dockerClient.killContainerCmd(containerId).exec();
            } catch (DockerException killEx) {
                log.warn("Failed to kill timed-out container {}: {}", containerId, killEx.getMessage());
            }
            throw new ExecutionTimeoutException("Execution exceeded " + timeoutSeconds + "s timeout", e);
        }
    }

    private String collectLogs(String containerId) {
        StringBuilder logs = new StringBuilder();
        try {
            dockerClient.logContainerCmd(containerId)
                    .withStdOut(true)
                    .withStdErr(true)
                    .exec(new ResultCallback.Adapter<Frame>() {
                        @Override
                        public void onNext(Frame frame) {
                            logs.append(new String(frame.getPayload(), StandardCharsets.UTF_8));
                        }
                    })
                    .awaitCompletion(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (DockerException e) {
            log.warn("Failed to collect logs for container {}: {}", containerId, e.getMessage());
        }
        return logs.toString();
    }

    private void removeContainer(String containerId) {
        try {
            dockerClient.removeContainerCmd(containerId).withForce(true).exec();
        } catch (DockerException e) {
            log.warn("Failed to remove container {}: {}", containerId, e.getMessage());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to serialize payload", e);
        }
    }

    private static class ExecutionTimeoutException extends RuntimeException {
        ExecutionTimeoutException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
