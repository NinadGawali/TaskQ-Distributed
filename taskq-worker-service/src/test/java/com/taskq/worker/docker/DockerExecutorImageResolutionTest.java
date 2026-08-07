package com.taskq.worker.docker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.DockerClient;
import com.taskq.worker.config.WorkerProperties;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Image-name resolution is pure string logic, so it is tested directly without a Docker
 * daemon. It matters because a wrong prefix means every job on AWS fails to pull.
 */
class DockerExecutorImageResolutionTest {

    private DockerExecutor executorWithPrefix(String registryPrefix) {
        WorkerProperties properties = new WorkerProperties(
                "worker-test", "http://localhost:8080", "localhost", 8081, 4, "test",
                new WorkerProperties.Heartbeat(5000),
                new WorkerProperties.Docker(268435456L, 0.5, 120, 60, false, registryPrefix),
                new WorkerProperties.Registration(1000, 30000));
        return new DockerExecutor(Mockito.mock(DockerClient.class), properties, new ObjectMapper(), new RegistryAuthenticator());
    }

    @Test
    void leavesImageUntouchedWhenNoPrefixConfigured() {
        assertThat(executorWithPrefix("").resolveImageName("taskq/sleep-simulator", "1.0.0"))
                .isEqualTo("taskq/sleep-simulator:1.0.0");
    }

    @Test
    void leavesImageUntouchedWhenPrefixIsNull() {
        assertThat(executorWithPrefix(null).resolveImageName("taskq/sleep-simulator", "1.0.0"))
                .isEqualTo("taskq/sleep-simulator:1.0.0");
    }

    @Test
    void prependsEcrRegistryHost() {
        DockerExecutor executor = executorWithPrefix("123456789012.dkr.ecr.ap-south-1.amazonaws.com/");

        assertThat(executor.resolveImageName("taskq/sleep-simulator", "1.0.0"))
                .isEqualTo("123456789012.dkr.ecr.ap-south-1.amazonaws.com/taskq/sleep-simulator:1.0.0");
    }

    @Test
    void addsSeparatorWhenPrefixHasNoTrailingSlash() {
        DockerExecutor executor = executorWithPrefix("123456789012.dkr.ecr.ap-south-1.amazonaws.com");

        assertThat(executor.resolveImageName("taskq/sleep-simulator", "1.0.0"))
                .isEqualTo("123456789012.dkr.ecr.ap-south-1.amazonaws.com/taskq/sleep-simulator:1.0.0");
    }

    /** An explicitly fully-qualified image must win over the configured default registry. */
    @Test
    void doesNotDoublePrefixAnImageThatAlreadyNamesARegistry() {
        DockerExecutor executor = executorWithPrefix("123456789012.dkr.ecr.ap-south-1.amazonaws.com/");

        assertThat(executor.resolveImageName("ghcr.io/acme/tool", "2.1"))
                .isEqualTo("ghcr.io/acme/tool:2.1");
        assertThat(executor.resolveImageName("localhost:5000/acme/tool", "2.1"))
                .isEqualTo("localhost:5000/acme/tool:2.1");
    }

    @Test
    void prefixesBareOfficialImageNames() {
        DockerExecutor executor = executorWithPrefix("registry.example.com/");

        assertThat(executor.resolveImageName("alpine", "3.20"))
                .isEqualTo("registry.example.com/alpine:3.20");
    }
}
