# TaskQ — Project Overview

## What TaskQ Is

TaskQ is a distributed task scheduling engine. Client applications submit **Jobs** (metadata describing a unit of work to run inside a Docker container). A central **Scheduler** decides *which* worker runs each job, *when*, and *under what scheduling policy*. Independent **Worker** services — running on separate EC2 instances — pull Docker images and execute containers, reporting results back to the Scheduler.

The system is explicitly modeled on the control-plane/data-plane split used by Kubernetes' scheduler, Nomad, Jenkins agents, and GitHub Actions runners:

- **Control plane (Scheduler)**: brain. Makes decisions. Never executes work.
- **Data plane (Workers)**: muscle. Executes Docker containers. Never makes scheduling decisions.

## Why This Project Exists

This is a distributed-systems learning/portfolio project, not a CRUD app. The value is in correctly modeling:

- Worker coordination without a separate coordinator service (the Scheduler *is* the coordinator)
- Pluggable scheduling algorithms (Strategy pattern) with zero coupling to persistence or transport
- A queue abstraction that can be swapped from an in-process `BlockingQueue` to Kafka without touching business logic
- Failure handling: worker crashes, scheduler restarts, timeouts, retries with exponential backoff, idempotent execution
- Health/liveness tracking via heartbeats, independent of job execution
- Infrastructure as code (Terraform) for a real multi-node AWS deployment

## V1 Constraints (Deliberate)

No Kafka, RabbitMQ, Redis, Kubernetes, Spring Cloud/Eureka, or gRPC in V1. All inter-service communication is REST. The job queue is `java.util.concurrent.BlockingQueue`. This is intentional: the architecture is designed so each of these can be swapped in later (see [12-future-extensibility.md](./12-future-extensibility.md)) *without changing scheduling business logic*, which is only possible if the abstractions are right from day one — hence the heavy up-front design work before any code is written.

## Functional Requirements

| ID | Requirement |
|----|-------------|
| FR-1 | Clients can submit a Job via REST with name, description, Docker image/tag, payload, priority, retry policy, and scheduling strategy. |
| FR-2 | Scheduler validates and persists every submitted Job before queueing it. |
| FR-3 | Scheduler maintains an in-memory queue of pending jobs, backed by durable state in PostgreSQL. |
| FR-4 | Workers register themselves with the Scheduler on startup, supplying capacity (max concurrency, resources). |
| FR-5 | Workers send a heartbeat every 5 seconds reporting CPU/memory/disk usage, running container count, and current load. |
| FR-6 | Scheduler marks a worker OFFLINE if no heartbeat is received within a configurable timeout (default 15s = 3 missed beats). |
| FR-7 | Offline workers are excluded from scheduling decisions. |
| FR-8 | Scheduler assigns queued jobs to eligible workers using a pluggable strategy (First Available, Round Robin, Least Loaded, Priority). |
| FR-9 | The active strategy is configuration-driven and swappable without code changes to the scheduler engine. |
| FR-10 | Workers execute assigned jobs as Docker containers (`docker pull` → `docker run` → `docker logs` → `docker rm`), honoring worker-level concurrency limits via `ExecutorService`. |
| FR-11 | Workers report execution status (RUNNING, SUCCEEDED, FAILED), exit code, logs, and duration back to the Scheduler via REST. |
| FR-12 | Failed jobs are retried per their retry policy (max attempts, exponential backoff) up to a configured limit, then marked permanently FAILED. |
| FR-13 | Execution is idempotent: a job cannot be double-executed due to duplicate dispatch, worker retries, or scheduler restart. |
| FR-14 | Clients can cancel a queued or running job. |
| FR-15 | Full job history (every state transition, every execution attempt) is retained for audit. |
| FR-16 | REST APIs expose job, worker, metrics, health, log, and dashboard data with filtering, search, sorting, and pagination. |
| FR-17 | A frontend dashboard visualizes jobs, workers, metrics, and logs in near-real time. |

## Non-Functional Requirements

| Category | Requirement |
|----------|-------------|
| **Availability** | Scheduler restart must not lose queued/in-flight job state (recovered from PostgreSQL on boot). |
| **Consistency** | A job is assigned to exactly one worker at a time; no double-dispatch under concurrent scheduling ticks. |
| **Scalability (design-time)** | Queue and registry are behind interfaces so BlockingQueue→Kafka and in-memory registry→Redis require no business-logic changes. |
| **Observability** | Every job execution carries a Correlation ID and Execution ID end-to-end through scheduler, worker, and container logs. |
| **Fault tolerance** | Worker crash, network partition, and Docker failure are all first-class handled failure modes, not exceptions that bubble up. |
| **Performance** | Scheduling decision latency should be O(number of alive workers), not O(job history). Heartbeat processing must not block job assignment. |
| **Security** | Worker↔Scheduler REST calls are restricted at the network layer via AWS Security Groups; IAM roles scope EC2 permissions minimally. |
| **Maintainability** | Clean Architecture layering; no business logic in controllers; no persistence logic in strategies; no scheduling logic in workers. |
| **Testability** | Every layer (repository, service, strategy, controller) unit-testable in isolation; Docker execution integration-testable via Testcontainers. |
| **Reproducibility** | Full AWS environment reproducible via `terraform init && terraform apply`. |

## Technology Stack

Java 21 · Spring Boot 3 · Spring Web · Spring Validation · Spring Data JPA/Hibernate · PostgreSQL · Docker · DockerHub · AWS EC2 · Terraform · springdoc-openapi (Swagger) · JUnit 5 · Mockito · SLF4J/Logback · Next.js (React) frontend.

## Document Index

See [README.md](./README.md) for the full documentation map and reading order.
