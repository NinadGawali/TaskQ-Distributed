# Future Extensibility

Every V1 constraint was chosen because the abstraction boundary needed to remove it later already exists. This document is the concrete "what exactly changes" answer for each one — the payoff of the interface-first design in [02-low-level-design.md](./02-low-level-design.md).

## BlockingQueue → Kafka

**Changes**: new `KafkaJobQueue implements JobQueue` (already sketched in [07-queue-design.md](./07-queue-design.md)), `spring-kafka` dependency, `taskq.scheduler.queue.impl=kafka` config, broker connection settings, topic provisioning (`taskq.jobs.pending`, possibly a delay/retry topic).
**Unchanged**: `SchedulerEngine`, all `SchedulingStrategy` implementations, `WorkerRegistry`, `RetryService`, every controller, every existing unit test that depends on the `JobQueue` interface (only a new implementation-specific test class is added).
**Trigger to actually do this**: need for multiple Scheduler instances sharing one queue (see Leader Election below), or job submission rate exceeding what a single-process in-memory queue can safely buffer against Postgres write latency.

## In-Memory Worker Registry → Redis

**Changes**: `WorkerRegistry` interface gets a `RedisWorkerRegistry` implementation (worker snapshots stored as Redis hashes with a TTL matching the heartbeat timeout — TTL expiry naturally implements the OFFLINE sweep instead of a manual `@Scheduled` scan). Adds `spring-data-redis` dependency and connection config.
**Unchanged**: `SchedulingStrategy` implementations (still consume `List<WorkerSnapshot>`, don't know or care where it came from), `SchedulerEngine`.
**Trigger**: multiple Scheduler instances need a shared view of worker liveness (a single in-process registry can't be seen by a second Scheduler process).

## REST → gRPC (Scheduler ↔ Worker)

**Changes**: `WorkerClient` interface gets a gRPC implementation (`GrpcWorkerClient`) using generated stubs from a `.proto` contract mirroring today's `JobExecutionRequest`/`ExecutionAck` DTOs; Worker's `ExecutionController` gains a gRPC service alongside (or instead of) its REST controller.
**Unchanged**: `SchedulerEngine`'s dispatch call site (`workerClient.dispatch(worker, request)`), the entire scheduling decision path, the DB schema, the frontend (still talks REST to the Scheduler — this swap is internal, scheduler↔worker only).
**Trigger**: dispatch/heartbeat volume where REST's per-call overhead (connection setup, JSON parsing) becomes measurable, or a need for server-streaming (e.g., live log tail without polling).

## EC2 Workers → Kubernetes Pods

**Changes**: `infra/terraform/modules/compute` worker resources replaced with a Kubernetes Deployment/Job manifest (or a Terraform Helm release); the Worker's Docker execution model (`DockerExecutor` shelling to the local Docker Engine) is replaced by either (a) each worker Pod still running Docker-in-Docker/host socket the same way, just orchestrated by K8s instead of raw EC2, or (b) a deeper change to a Kubernetes Job-per-execution model where the Scheduler creates a K8s Job object instead of calling a Worker's `/execute` endpoint.
**Unchanged (option a)**: `DockerExecutor`, `ExecutionService`, the entire Scheduler↔Worker REST contract — only the deployment mechanism changes, workers are still long-lived processes that register/heartbeat/execute exactly as now.
**Changed more (option b)**: this is the point where "Worker" as a concept partially dissolves into "Scheduler creates Kubernetes Jobs directly" — closer to how Kubernetes' own scheduler works. This is explicitly a V3+ direction, not a drop-in swap, and is noted here so it's not conflated with the simpler option (a).
**Trigger**: need for auto-scaling worker capacity, multi-tenant isolation stronger than container-level, or scheduling onto heterogeneous node pools (GPU nodes, spot instances).

## Docker → containerd

**Changes**: `DockerExecutor`'s Adapter boundary ([02-low-level-design.md](./02-low-level-design.md#design-patterns-used-and-why)) gets a `ContainerdExecutor` implementation using the containerd client API instead of Docker CLI/API calls, implementing the same internal `ContainerRuntime` port (`pull`/`run`/`logs`/`remove`).
**Unchanged**: `ExecutionService`, `ExecutionController`, job image contract (still standard OCI images from DockerHub — containerd pulls OCI images natively), the payload/env-var injection contract in [09-docker-jobs.md](./09-docker-jobs.md).
**Trigger**: running on infrastructure where Docker Engine specifically isn't available/desired (e.g., a K8s node using containerd directly) — this pairs naturally with the "EC2 → K8s Pods" migration above.

## Single Scheduler → Leader Election

**Changes**: introduce a leader-election mechanism (simplest: a `scheduler_leader_lease` row in PostgreSQL with an expiring lease + `UPDATE ... WHERE lease_expires_at < now()` compare-and-swap, avoiding a new infra dependency; alternative: leverage the same coordination substrate as whichever registry backend is active, e.g. a Redis lock if Redis was already adopted above). Only the elected leader runs `SchedulerEngine`'s dispatch loop and `WorkerHealthMonitor`'s sweep; standby instances serve read-only REST traffic (job/worker queries) so the API stays available even while a new leader is being elected.
**Unchanged**: `SchedulingStrategy`, `JobQueue`/`WorkerRegistry` interfaces (though their *implementations* likely need to already be Kafka/Redis-backed — see above — before multiple Scheduler instances can safely share state; leader election solves "who decides," not "how do decisions see shared state").
**Trigger**: Scheduler becoming a single point of failure is no longer acceptable — i.e., once this project moves past "learning distributed scheduling" into "operating it for real."

## Summary Table

| V1 Component | V1 Implementation | Future Replacement | Interface That Makes It Swappable |
|---|---|---|---|
| Job Queue | `BlockingJobQueue` (`PriorityBlockingQueue`) | Kafka | `JobQueue` |
| Worker Registry | In-memory `ConcurrentHashMap`-backed | Redis | `WorkerRegistry` |
| Scheduler↔Worker transport | REST (`RestTemplate`/`WebClient`) | gRPC | `WorkerClient` |
| Worker compute | EC2 + Docker Engine | Kubernetes Pods | Terraform module + `ContainerRuntime` port |
| Container runtime | Docker CLI/API | containerd | `ContainerRuntime` (via `DockerExecutor`/`ContainerdExecutor`) |
| Scheduler topology | Single instance | Leader-elected cluster | PostgreSQL lease row (or Redis lock) + read-only standby mode |

Every row above is swappable in isolation — none require touching `SchedulingStrategy` implementations, the database schema's core tables, or the REST contract exposed to *clients* (only internal Scheduler↔Worker plumbing changes). That independence is the actual architectural achievement this design is aiming for, and is what the layering rules in [02-low-level-design.md](./02-low-level-design.md#layering-rules-enforced-by-code-review--package-boundaries) exist to protect.
