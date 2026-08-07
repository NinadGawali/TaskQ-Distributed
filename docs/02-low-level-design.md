# Low-Level Design

## Multi-Module Layout

Two independently deployable Spring Boot applications, plus a shared module for DTOs/contracts that both depend on (so REST contracts can't drift between them), plus a Next.js frontend.

```
taskq-distributed-scheduler/
├── taskq-common/                # shared DTOs, enums, exceptions used by both services (no business logic)
├── taskq-scheduler-service/      # the brain — never touches Docker
├── taskq-worker-service/         # the executor — never makes scheduling decisions
├── taskq-jobs/                   # 10 standalone Dockerized job repos (see 09-docker-jobs.md)
├── taskq-frontend/               # Next.js dashboard
├── infra/terraform/              # AWS infrastructure as code
└── docs/                         # this documentation set
```

`taskq-common` contains only: request/response DTOs, shared enums (`JobStatus`, `ExecutionStatus`, `WorkerStatus`, `SchedulingStrategyType`, `RetryPolicyType`), and API error contracts. It has no dependency on Spring Data or Docker — pure POJOs/records — so neither service is coupled to the other's implementation, only to a shared wire contract.

## Package Structure — `taskq-scheduler-service`

```
com.taskq.scheduler
├── controller/            # REST endpoints only — validate, delegate, map to response DTOs
│   ├── JobController
│   ├── WorkerController
│   ├── MetricsController
│   ├── HealthController
│   └── DashboardController
├── dto/                   # request/response records specific to scheduler API surface
├── entity/                # JPA entities — Job, Worker, JobExecution, JobHistory,
│                          # WorkerHeartbeat, WorkerMetrics, ExecutionLog, RetryHistory
├── repository/            # Spring Data JPA interfaces — data access ONLY, no logic
├── service/               # application/use-case services
│   ├── JobService
│   ├── WorkerRegistrationService
│   ├── HeartbeatService
│   ├── RetryService
│   └── MetricsService
├── scheduler/             # the scheduling engine itself
│   ├── SchedulerEngine          # the @Scheduled loop: dequeue -> select worker -> dispatch
│   ├── JobDispatcher             # talks to WorkerClient, handles dispatch failure
│   └── WorkerHealthMonitor       # @Scheduled: sweep heartbeats, flip OFFLINE workers
├── strategy/               # Strategy pattern — scheduling algorithms
│   ├── SchedulingStrategy         # interface: selectWorker(Job, List<WorkerSnapshot>)
│   ├── FirstAvailableStrategy
│   ├── RoundRobinStrategy
│   ├── LeastLoadedStrategy
│   ├── PriorityStrategy
│   └── SchedulingStrategyFactory  # Factory pattern — resolves active strategy from config
├── queue/                  # Queue abstraction — see 07-queue-design.md
│   ├── JobQueue                   # interface: enqueue/dequeue/size/peek
│   └── BlockingJobQueue           # V1 implementation, java.util.concurrent.LinkedBlockingQueue
├── registry/                # Worker Registry — in-memory view of worker liveness/capacity
│   ├── WorkerRegistry
│   └── WorkerSnapshot             # immutable value object consumed by strategies
├── worker/                  # outbound client to Worker services (NOT worker business logic)
│   └── WorkerClient               # REST client: dispatch(job, worker), cancel(jobId, worker)
├── docker/                  # DTOs describing the *intent* to run a container (image, tag, env)
│                             # scheduler never executes; this package only shapes the payload
├── config/                  # Spring config: DataSource, ExecutorService beans, strategy config,
│                             # heartbeat timeout, retry policy defaults, OpenAPI config
├── exception/                # domain exceptions + @ControllerAdvice global handler
├── metrics/                  # Micrometer/custom metric publishers (queue depth, worker util %)
├── monitoring/                # correlation-id filter, structured logging (MDC) setup
└── util/                     # small pure helpers (backoff calculators, id generators)
```

## Package Structure — `taskq-worker-service`

```
com.taskq.worker
├── controller/
│   ├── ExecutionController     # POST /execute, POST /cancel/{executionId}, GET /status
│   └── HealthController
├── dto/
├── service/
│   ├── ExecutionService           # accept job -> submit to executor pool -> track handle
│   └── CallbackService            # reports status/logs back to Scheduler via REST
├── docker/
│   ├── DockerExecutor             # pull / run / logs / rm — wraps Docker CLI or Docker Java API
│   └── ContainerResult            # exit code, logs, duration
├── concurrency/
│   └── ExecutionPoolConfig        # ExecutorService bean, configurable pool size
├── heartbeat/
│   ├── HeartbeatPublisher          # @Scheduled every 5s
│   └── ResourceMonitor             # CPU/mem/disk via OSHI or /proc
├── registration/
│   └── SchedulerRegistrationClient # registers with scheduler on ApplicationReadyEvent
├── config/
├── exception/
└── util/
```

**Enforcement of the "workers don't schedule" rule**: `taskq-worker-service` has no dependency on `taskq-scheduler-service` and no `strategy`/`queue`/`registry` packages at all — the constraint is structural, not just a naming convention.

## Key Interfaces (Class Design)

```java
// strategy/SchedulingStrategy.java
public interface SchedulingStrategy {
    Optional<WorkerSnapshot> selectWorker(Job job, List<WorkerSnapshot> eligibleWorkers);
    SchedulingStrategyType type();
}

// queue/JobQueue.java  -- swappable with a Kafka-backed impl later, see 07-queue-design.md
public interface JobQueue {
    void enqueue(QueuedJob job);
    QueuedJob dequeue() throws InterruptedException;   // blocking take()
    int size();
}

// registry/WorkerRegistry.java
public interface WorkerRegistry {
    void register(WorkerSnapshot worker);
    void updateHeartbeat(String workerId, WorkerMetricsSnapshot metrics);
    List<WorkerSnapshot> eligibleWorkers();             // ONLINE + has capacity
    void markOffline(String workerId);
}

// worker/WorkerClient.java
public interface WorkerClient {
    ExecutionAck dispatch(WorkerSnapshot worker, JobExecutionRequest request);
    void cancel(WorkerSnapshot worker, UUID executionId);
}
```

`SchedulerEngine` depends only on these four interfaces plus `RetryService`. It has **no** knowledge of JPA, `BlockingQueue`, or REST — those are injected implementations. This is what makes "swap BlockingQueue for Kafka" a one-class change (new `KafkaJobQueue implements JobQueue`, rebind the Spring bean) rather than a rewrite.

## Design Patterns Used (and why)

| Pattern | Where | Why |
|---|---|---|
| **Strategy** | `SchedulingStrategy` + 4 implementations | Scheduling algorithm must change per-job or per-deployment without touching `SchedulerEngine`. This is the core teaching goal of the project. |
| **Factory** | `SchedulingStrategyFactory` | Resolves the correct `SchedulingStrategy` bean from a job's `schedulingStrategy` field or global config, without `SchedulerEngine` knowing concrete types (`if/else` chains forbidden). |
| **Repository** | `JobRepository`, `WorkerRepository`, etc. (Spring Data JPA) | Isolates persistence details from services; services depend on interfaces, enabling repository-layer unit tests with an in-memory DB and service-layer tests with Mockito. |
| **Builder** | `JobExecutionRequest.builder()...build()`, `WorkerSnapshot.builder()` | These objects have many optional fields (payload, retry policy, resource hints); telescoping constructors would be unreadable. Using Java records with a compact builder (Lombok `@Builder` or manual) keeps construction explicit and immutable. |
| **Dependency Injection** | Everywhere, via Spring | Enables swapping `JobQueue`/`WorkerRegistry`/`WorkerClient` implementations per environment (test vs. prod) and testing services in isolation. |
| **Observer** (event-driven) | Spring `ApplicationEventPublisher` for `JobStatusChangedEvent`, `WorkerOfflineEvent` | Decouples side effects (metrics update, history logging, notification hooks) from the code path that changes state — `JobService.updateStatus()` doesn't need to know who cares that status changed. |
| **Template Method** | `AbstractExecutionCallbackHandler` in worker's `CallbackService` | Fixed skeleton (build payload → attach correlation headers → POST with retry) with one varying step (which status is being reported); avoids duplicating the HTTP-call scaffolding for RUNNING/SUCCEEDED/FAILED callbacks. |
| **Adapter** | `DockerExecutor` wraps the Docker CLI/API | Isolates the rest of the worker from the exact mechanism (shell-exec `docker` CLI vs. `docker-java` client library) used to talk to the Docker Engine — the mechanism can change without touching `ExecutionService`. |

## Layering Rules (enforced by code review / package boundaries)

1. **Controllers** never inject a `Repository` directly — only `Service` types.
2. **Services** never construct SQL/JPQL — only call `Repository` methods.
3. **Strategies** are pure functions of `(Job, List<WorkerSnapshot>) -> Optional<WorkerSnapshot>` — no `@Autowired Repository`, no HTTP calls. This is what makes them trivially unit-testable with plain data.
4. **`SchedulerEngine`** is the only class allowed to call both `JobQueue` and `WorkerClient` — it's the composition root for a scheduling tick.
5. Worker's `DockerExecutor` is the **only** class that shells out to Docker. Nothing in the worker's `controller` or `service` layer talks to Docker directly.

Full REST API contracts: [04-api-contracts.md](./04-api-contracts.md). Database schema backing these entities: [03-database-design.md](./03-database-design.md).
