package com.taskq.scheduler.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Short, explicit timeouts on the Scheduler->Worker HTTP client: a worker that doesn't answer
 * quickly must not stall the single-threaded scheduling loop — see
 * docs/05-sequence-flows.md (Scheduling & Execution Flow, dispatch-rejected branch).
 */
@Configuration
public class WorkerClientConfig {

    @Bean
    public RestClient.Builder restClientBuilder(SchedulerProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.workerClient().connectTimeoutMs());
        factory.setReadTimeout(properties.workerClient().readTimeoutMs());
        return RestClient.builder().requestFactory(factory);
    }
}
