# TaskQ — Distributed Container Scheduler

A distributed task scheduling engine. Clients submit **jobs**; a central **Scheduler** decides
which worker runs each one, when, and under which scheduling policy; independent **Workers**
execute them as Docker containers and report results back.

It is modelled on the control-plane / data-plane split used by the Kubernetes scheduler,
HashiCorp Nomad, Jenkins agents and GitHub Actions runners:

- **Scheduler (control plane)** — makes every decision. Never executes a container.
- **Worker (data plane)** — executes containers. Never makes a scheduling decision.

This is deliberately not a CRUD app. The interesting parts are worker coordination without a
separate coordinator, pluggable scheduling algorithms, a queue abstraction designed to be
swapped for Kafka, idempotent retries with exponential backoff, and heartbeat-based failure
detection — all of it running for real on AWS.

**Status:** complete and deployed. 130 Java source files, 61 tests, 11 frontend routes,
12 container images, full Terraform stack verified against a live AWS account.

---
## Demo Video

https://github.com/user-attachments/assets/a056f30b-ba01-4596-a6e3-601c5cdeb31b


---
## Architecture

```mermaid
graph TB
    Client[Clients / CI] -->|POST /api/v1/jobs| SCHED
    FE[Next.js Dashboard] -->|REST| SCHED

    subgraph ControlPlane["Control plane"]
        SCHED[Scheduler Service<br/>queue · registry · strategies · retries]
        DB[(PostgreSQL<br/>source of truth)]
        SCHED <--> DB
    end

    subgraph DataPlane["Data plane"]
        W1[Worker 1<br/>ExecutorService + Docker]
        W2[Worker 2<br/>ExecutorService + Docker]
    end

    SCHED -->|POST /execute| W1
    SCHED -->|POST /execute| W2
    W1 -->|register · heartbeat 5s · callbacks| SCHED
    W2 -->|register · heartbeat 5s · callbacks| SCHED
    W1 --> D1[(Job containers)]
    W2 --> D2[(Job containers)]
```

**Key invariant:** PostgreSQL is the source of truth. The in-memory queue and worker registry
are disposable projections, fully rebuildable from the database plus one heartbeat cycle — the
same principle etcd/scheduler-cache uses in Kubernetes. A scheduler restart loses nothing.

---

## Tech stack

| Layer | Choice |
|---|---|
| Language / runtime | Java 17, Spring Boot 3.3 |
| Persistence | PostgreSQL 16, Spring Data JPA, Flyway migrations |
| Container execution | Docker Engine via `docker-java` |
| Transport | REST (deliberately — no gRPC/Kafka in V1) |
| Frontend | Next.js 14, TypeScript, Tailwind, SWR |
| Infrastructure | Terraform, AWS (EC2, VPC, ECR, IAM, SSM) |
| Testing | JUnit 5, Mockito, AssertJ, **Testcontainers** |
| Docs | Markdown + Mermaid (14 documents) |

---

## Quick start (local)

Requires Docker and JDK 17.

```bash
# 1. Build everything
mvn -T1C install

# 2. Build the 10 job images
cd taskq-jobs && bash build-all.sh && cd ..

# 3. Start Postgres + Scheduler + Worker
docker compose up -d
```

Submit a job:

```bash
curl -X POST http://localhost:8080/api/v1/jobs \
  -H "Content-Type: application/json" \
  -d '{
    "name": "demo",
    "dockerImage": "taskq/sleep-simulator",
    "dockerTag": "1.0.0",
    "payload": { "durationSeconds": 5, "simulateFailure": false },
    "priority": 1,
    "schedulingStrategy": "LEAST_LOADED",
    "retryPolicy": { "type": "EXPONENTIAL_BACKOFF", "maxRetries": 2,
                     "initialDelayMs": 1000, "maxDelayMs": 8000 }
  }'
```

Run the dashboard:

```bash
cd taskq-frontend
npm install && npm run dev     # http://localhost:3000
```

### Load testing

```bash
./scripts/submit-jobs.sh -n 20 --watch          # 20 jobs, watch to completion
./scripts/submit-jobs.sh -n 20 -f 30 --watch    # 30% fail → exercises the retry path
./scripts/submit-jobs.sh --help
```

Reports queue depth, per-worker distribution and retry counts as the burst drains.

---

## Repository layout

```
taskq-common/              Shared DTOs + enums — the wire contract both services compile against
taskq-scheduler-service/   Control plane: queue, registry, strategies, dispatcher, retries, REST API
taskq-worker-service/      Data plane: registration, heartbeats, Docker execution, callbacks
taskq-jobs/                10 standalone, zero-dependency Dockerised jobs
taskq-frontend/            Next.js operations dashboard (11 routes)
infra/terraform/           AWS: VPC, subnets, SGs, IAM, ECR, EC2, Elastic IP
scripts/                   push-images.sh · submit-jobs.sh
docs/                      14 design documents (start at docs/README.md)
```

The worker module has **no** dependency on the scheduler module and no `strategy`/`queue`/
`registry` packages at all — "workers don't schedule" is enforced structurally, not by
convention.

---

## Core concepts

### Scheduling algorithms (Strategy pattern)

| Strategy | Selects on | Use case |
|---|---|---|
| `FIRST_AVAILABLE` | Registration order | Lowest overhead baseline |
| `ROUND_ROBIN` | Rotating cursor | Even job-count distribution |
| `LEAST_LOADED` | `currentLoad / maxConcurrency` | **Default** — fair across heterogeneous workers |
| `PRIORITY` | Queue ordering, then delegates worker choice | Mixed-urgency workloads |

Strategies are pure functions of `(job, eligibleWorkers) → Optional<worker>`. No repository, no
HTTP — which is why they are trivially unit-testable. Adding a fifth is one `@Component` class;
`SchedulerEngine` never changes.

Priority is deliberately kept separate: it answers *which job runs next*, while the others
answer *which worker gets it*. Conflating them would make priority uncombinable with the rest.

### Queue abstraction

`JobQueue` is a four-method interface. V1 uses `PriorityBlockingQueue`; a `KafkaJobQueue` is a
new class plus a config property, with **zero** changes to `SchedulerEngine`, any strategy, the
registry, or any test that mocks the interface.

One invariant is load-bearing: **jobs are published to the queue only after the database
transaction commits** (`JobQueuePublisher`). The queue carries IDs, not data — publishing
pre-commit lets the engine dequeue an ID whose row it cannot yet see. See the engineering
notes below.

### Failure handling

| Failure | Handling |
|---|---|
| Worker crash | Missed heartbeats → `OFFLINE` → in-flight executions marked `ORPHANED` → retried |
| Scheduler restart | Queue rebuilt from Postgres; mid-flight executions reconciled |
| Container failure | Non-zero exit → retry with exponential backoff + jitter |
| Dispatch rejected | Worker at capacity → requeued for a different worker |
| Job not yet visible | Bounded requeue, never dropped |
| Timeout | Container killed, execution failed, retried per policy |

Executions are `ORPHANED` rather than `FAILED` when a worker vanishes — the scheduler lost
*visibility*, which is not the same as knowing the job failed. That distinction is what makes
reconciliation on worker reconnect possible.

---

## The 10 job images

Each is an independent, **zero-dependency** Java app (JDK built-ins only — `javax.imageio`,
`java.util.zip`, `java.util.regex`), doing genuine work for 5–20s with a configurable failure
mode.

| Job | Work | Simulated failure |
|---|---|---|
| `sleep-simulator` | Sleeps a set duration | On demand — the retry-flow fixture |
| `prime-calculator` | Trial-division primes (CPU-bound) | Input beyond sanity bound → exit **2** |
| `matrix-multiplier` | Naive O(n³) multiply | Genuine `OutOfMemoryError` |
| `compression-util` | GZIP/ZIP + ratio reporting | Unsupported format |
| `csv-processor` | Parses CSV, per-column aggregates | Schema mismatch |
| `json-validator` | Structural + required-field validation | Invalid document (highest rate — that's its job) |
| `log-analyzer` | Regex scan, matches by level | Invalid regex |
| `image-resizer` | Real image rescale via `javax.imageio` | Unreadable source |
| `pdf-generator` | Writes a **valid PDF 1.4** byte-by-byte (correct xref + trailer) | Malformed template |
| `report-generator` | Fixed-width aggregate report | Missing required field |

Duration is paced into the documented 5–20s envelope so scheduling behaviour is a property of
the fixture, not of how fast the host happens to be.

---

## API

| Endpoint | Purpose |
|---|---|
| `POST /api/v1/jobs` | Submit a job |
| `GET /api/v1/jobs?status=&search=&page=&size=&sort=` | List — server-side search over name/description/image |
| `GET /api/v1/jobs/{id}` · `/executions` · `/history` · `/logs` | Detail, attempt chain, transition timeline, output |
| `POST /api/v1/jobs/{id}/cancel` | Cancel a queued or running job |
| `POST /api/v1/workers/register` · `/{id}/heartbeats` | Worker self-registration and liveness |
| `GET /api/v1/workers` · `/{id}` | Registry view |
| `GET /api/v1/logs?correlationId=&executionId=&workerId=&logLevel=` | Cross-cutting log search |
| `GET /api/v1/dashboard` · `/metrics` | Aggregate metrics |

Swagger UI at `/swagger-ui.html`. Full contracts: [`docs/04-api-contracts.md`](./docs/04-api-contracts.md).

Every request carries a **correlation ID** (generated if absent), propagated through MDC into
scheduler logs, the worker, and the job container's own environment — so one ID traces a job
end-to-end across three processes.

---

## Testing

```bash
mvn -T1C install        # 61 tests across 13 classes
```

| Layer | Approach |
|---|---|
| Strategies, backoff, registry | Plain JUnit — pure functions, no Spring context |
| Services, dispatcher | Mockito — all 6 dispatch branches incl. failure paths |
| Controllers | `@WebMvcTest` — status codes, validation, error envelope |
| Repositories | **Testcontainers + real PostgreSQL** — `jsonb`, ordering, aggregates, cross-page search |

Postgres is real rather than H2 on purpose: the schema uses `jsonb` and `TIMESTAMPTZ`, which H2
emulates differently. It also means `ddl-auto=validate` fails the build if the Flyway migration
and the JPA entities ever drift apart.

---

## AWS deployment

```bash
cd infra/terraform
cp environments/dev/terraform.tfvars.example environments/dev/terraform.tfvars
# set allowed_dashboard_cidr to "$(curl -s https://checkip.amazonaws.com)/32" and a db_password

terraform init && terraform apply -var-file=environments/dev/terraform.tfvars
cd ../.. && ./scripts/push-images.sh "$(terraform -chdir=infra/terraform output -raw ecr_registry_url)"
```

Provisions ~50 resources: VPC, 2 AZ subnets, security groups that reference **each other**
rather than CIDRs, IAM roles (SSM + ECR read), 12 ECR repositories, 1 scheduler EC2 with an
Elastic IP, and N worker EC2 instances that self-register on boot.

Roughly **$0.09/hour**. `terraform destroy` removes everything — ECR repos use `force_delete`
so teardown never blocks on stored images.

Details and runbook: [`infra/terraform/README.md`](./infra/terraform/README.md).

---

## Engineering notes — bugs the tests and the deploy actually caught

The genuinely instructive part of this project. Each of these was found by running the system,
not by reading the code.

| # | Bug | Why it mattered |
|---|---|---|
| 1 | **`long` overflow in backoff** | `1000 × 2^62` wrapped to exactly `0`, silently disabling the retry delay. Caught by a unit test asserting the delay stays positive at high attempt counts. Fixed with a saturating doubling loop. |
| 2 | **Missing `-parameters` compiler flag** | `spring-boot-starter-parent` sets it by default; this project uses its own aggregator parent, so every `@PathVariable` failed at runtime. All heartbeats were 400ing. |
| 3 | **Scheduler restart bricked the cluster** | `updateHeartbeat` used `computeIfPresent` — a no-op for unknown workers. The registry starts empty on restart and workers only self-register at *their* startup, so heartbeats could never repopulate it. Every job stalled in `QUEUED` **forever**. |
| 4 | **Publish-before-commit race** | `submitJob` is `@Transactional` and enqueued the job ID before the INSERT committed. The engine dequeued it ~2ms later, found no row, and **dropped it**. The job sat in `QUEUED` permanently. Fixed by deferring publication to after-commit, plus a bounded requeue so "not found" is never fatal. |
| 5 | **ECR auth on the wrong layer** | `amazon-ecr-credential-helper` authenticates the `docker` **CLI**, but the worker pulls via docker-java's **HTTP API**, where the *client* must send `X-Registry-Auth`. Every pull on AWS failed with `no basic auth credentials`. |
| 6 | **IMDS hop limit blocked containers** | Default is 1; traffic from a container crosses the docker bridge — one extra hop — so the AWS SDK inside the worker would find no credentials. Set to 2. |

Bugs 3 and 4 both produce the same fingerprint, worth knowing: **`queued > 0` in the database
while `queueSize == 0` in the dashboard.** Bugs 5 and 6 were invisible to `terraform plan` and
to every local test — only a real deployment surfaced them.

Two observability defects were fixed alongside, because they are *why* those stalls were hard
to diagnose: `SchedulerEngine` caught `Exception` rather than `Throwable` (an `Error` would kill
the dispatch loop silently while the service still looked healthy), and worker starvation was
logged at `DEBUG` (now a throttled `WARN` reporting starvation duration and queue depth).

---

## Future extensibility

Every V1 constraint has a defined migration path, and each is swappable in isolation — none
require touching the strategies, the schema, or the client-facing API.

| Component | V1 | Next | Seam |
|---|---|---|---|
| Queue | `PriorityBlockingQueue` | Kafka | `JobQueue` |
| Registry | In-memory map | Redis | `WorkerRegistry` |
| Scheduler↔Worker | REST | gRPC | `WorkerClient` |
| Container runtime | Docker | containerd | `DockerExecutor` adapter |
| Compute | EC2 | Kubernetes | Terraform module |
| Topology | Single scheduler | Leader election | Postgres lease row |

Exact deltas: [`docs/12-future-extensibility.md`](./docs/12-future-extensibility.md).

---

## Documentation

Fourteen documents in [`docs/`](./docs/README.md), written before implementation and corrected
where reality disagreed:

| | |
|---|---|
| [Overview & requirements](./docs/00-overview.md) | [High-level design](./docs/01-high-level-design.md) |
| [Low-level design](./docs/02-low-level-design.md) | [Database design + ER](./docs/03-database-design.md) |
| [API contracts](./docs/04-api-contracts.md) | [Sequence flows](./docs/05-sequence-flows.md) |
| [Scheduling algorithms](./docs/06-scheduling-algorithms.md) | [Queue design](./docs/07-queue-design.md) |
| [AWS & Terraform](./docs/08-aws-terraform.md) | [Docker jobs](./docs/09-docker-jobs.md) |
| [Frontend design](./docs/10-frontend-design.md) | [Testing strategy](./docs/11-testing-strategy.md) |
| [Future extensibility](./docs/12-future-extensibility.md) | |

Where the design and the implementation diverged, the documents say so and explain why — for
example ECR replacing DockerHub, and the three user-data corrections in the AWS doc.

## License

See [LICENSE](./LICENSE).
