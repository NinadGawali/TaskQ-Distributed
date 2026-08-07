# High-Level Design

## System Context

```mermaid
graph TB
    Client[Client Apps / CI Systems]
    FE[Frontend Dashboard<br/>Next.js]
    SCHED[Scheduler Service<br/>Spring Boot]
    DB[(PostgreSQL<br/>Job Store)]
    W1[Worker 1<br/>Spring Boot + Docker Engine]
    W2[Worker 2<br/>Spring Boot + Docker Engine]
    DH[(DockerHub)]

    Client -->|POST /api/v1/jobs| SCHED
    FE -->|REST| SCHED
    SCHED -->|JPA| DB
    SCHED -->|POST /execute| W1
    SCHED -->|POST /execute| W2
    W1 -->|heartbeat every 5s| SCHED
    W2 -->|heartbeat every 5s| SCHED
    W1 -->|status callback| SCHED
    W2 -->|status callback| SCHED
    W1 -->|docker pull| DH
    W2 -->|docker pull| DH
```

The Scheduler never talks to Docker. Workers never talk to PostgreSQL or make scheduling decisions. This separation is enforced structurally (module boundaries), not just by convention — see [02-low-level-design.md](./02-low-level-design.md).

## Component Diagram (Scheduler Service)

```mermaid
graph LR
    subgraph "Scheduler Service"
        C[Controllers<br/>Job/Worker/Metrics/Health]
        S[Application Services]
        SE[Scheduler Engine]
        ST[Strategy Layer<br/>FirstAvailable/RoundRobin/LeastLoaded/Priority]
        Q[Job Queue Abstraction<br/>BlockingQueueImpl]
        WR[Worker Registry]
        R[Repositories<br/>Spring Data JPA]
        DC[Docker/Worker Client<br/>RestTemplate/WebClient]
    end
    C --> S
    S --> Q
    S --> R
    SE --> Q
    SE --> ST
    SE --> WR
    SE --> DC
    DC -->|REST| Worker[(Worker Service)]
    R --> DB[(PostgreSQL)]
```

- **Controllers** are thin: validate input (`@Valid` DTOs), delegate to services, map results to responses. No business logic.
- **Application Services** orchestrate use cases (submit job, cancel job, register worker, record heartbeat).
- **Scheduler Engine** is a background process (scheduled task) that: pulls next job from the queue, asks the active **Strategy** for a target worker via the **Worker Registry**, and dispatches via the **Worker Client**.
- **Strategy Layer** is pure decision logic — given a job and a list of eligible workers, return one worker. No DB or HTTP calls inside a strategy.
- **Worker Registry** is the in-memory (V1) source of truth for worker liveness/capacity, kept consistent with the `workers`/`worker_heartbeats` tables.
- **Queue Abstraction** decouples "how jobs wait to be scheduled" from "how they are stored/persisted" — see [07-queue-design.md](./07-queue-design.md).

## Component Diagram (Worker Service)

```mermaid
graph LR
    subgraph "Worker Service"
        WC[Worker Controller<br/>/execute /cancel /status]
        WS[Execution Service]
        EX[ExecutorService<br/>bounded thread pool]
        DE[Docker Executor<br/>pull/run/logs/rm]
        HB[Heartbeat Publisher<br/>@Scheduled every 5s]
        RM[Resource Monitor<br/>CPU/Mem/Disk]
        REG[Registration Client]
    end
    WC --> WS --> EX --> DE
    DE -->|Docker CLI/API| Docker[(Docker Engine)]
    HB --> RM
    HB -->|POST /heartbeats| Scheduler[(Scheduler Service)]
    REG -->|POST /workers/register| Scheduler
    WS -->|POST /jobs/executions/callback| Scheduler
```

A Worker has **zero** persistence layer and **zero** scheduling logic. It is a stateless executor: given a job spec, run it, report back. This makes workers horizontally scalable and disposable — a crashed worker loses nothing the Scheduler didn't already know about (see [scheduling flow / failure recovery](./05-sequence-flows.md)).

## Deployment Architecture

```mermaid
graph TB
    subgraph "AWS VPC (10.0.0.0/16)"
        subgraph "Public Subnet A"
            EIP[Elastic IP]
            SCHED_EC2[EC2: taskq-scheduler<br/>t3.medium<br/>Scheduler + PostgreSQL]
        end
        subgraph "Public Subnet B"
            W1_EC2[EC2: taskq-worker-1<br/>t3.small<br/>Worker + Docker Engine]
            W2_EC2[EC2: taskq-worker-2<br/>t3.small<br/>Worker + Docker Engine]
        end
        SG_SCHED[SG: scheduler-sg<br/>8080 from VPC + user IP<br/>5432 from workers]
        SG_WORKER[SG: worker-sg<br/>8081 from scheduler-sg<br/>egress: DockerHub, scheduler]
    end
    EIP --> SCHED_EC2
    Internet((Internet)) -->|HTTPS 443/ 8080| EIP
    SCHED_EC2 <-->|REST 8081| W1_EC2
    SCHED_EC2 <-->|REST 8081| W2_EC2
    W1_EC2 -->|pull images| DockerHub[(DockerHub)]
    W2_EC2 -->|pull images| DockerHub
```

PostgreSQL runs alongside the Scheduler on the same instance in V1 (simplest reproducible Terraform footprint); it is a standalone Docker container / managed service candidate for V2 (RDS), which requires no application code change since access is entirely through Spring Data JPA against a configurable JDBC URL. Full detail in [08-aws-terraform.md](./08-aws-terraform.md).

## Request Flow (Job Submission → Completion)

```mermaid
sequenceDiagram
    participant Client
    participant SchedAPI as Scheduler REST API
    participant SchedSvc as JobService
    participant DB as PostgreSQL
    participant Queue as JobQueue
    participant Engine as SchedulerEngine
    participant Strategy
    participant Registry as WorkerRegistry
    participant Worker

    Client->>SchedAPI: POST /api/v1/jobs
    SchedAPI->>SchedSvc: submitJob(dto)
    SchedSvc->>DB: INSERT job (status=QUEUED)
    SchedSvc->>Queue: enqueue(jobId)
    SchedSvc-->>Client: 201 Created {jobId, status: QUEUED}

    loop every poll interval
        Engine->>Queue: take()
        Engine->>Registry: getEligibleWorkers()
        Engine->>Strategy: selectWorker(job, workers)
        Strategy-->>Engine: workerId
        Engine->>DB: UPDATE job SET status=ASSIGNED, worker_id
        Engine->>Worker: POST /worker/api/v1/execute
        Worker-->>Engine: 202 Accepted
    end

    Worker->>Worker: docker pull, docker run
    Worker->>SchedAPI: POST /jobs/{id}/executions/callback (RUNNING)
    SchedAPI->>DB: UPDATE execution status
    Worker->>Worker: docker logs, docker rm
    Worker->>SchedAPI: POST /jobs/{id}/executions/callback (SUCCEEDED/FAILED, exitCode, logs)
    SchedAPI->>DB: UPDATE job + job_execution + execution_logs
```

Detailed flows for registration, heartbeats, retry/backoff, and failure recovery are in [05-sequence-flows.md](./05-sequence-flows.md).
