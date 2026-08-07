# Database Design

PostgreSQL, accessed exclusively by the Scheduler service via Spring Data JPA. Workers have **no** direct database access — this is a hard architectural boundary (workers are stateless executors that only speak REST to the Scheduler).

## ER Diagram

```mermaid
erDiagram
    JOBS ||--o{ JOB_EXECUTIONS : "has attempts"
    JOBS ||--o{ JOB_HISTORY : "state transitions"
    JOBS ||--o{ RETRY_HISTORY : "retry attempts"
    JOB_EXECUTIONS ||--o{ EXECUTION_LOGS : "produces"
    JOB_EXECUTIONS }o--|| WORKERS : "executed by"
    WORKERS ||--o{ WORKER_HEARTBEATS : "sends"
    WORKERS ||--o{ WORKER_METRICS : "reports"
    RETRY_HISTORY }o--|| JOB_EXECUTIONS : "retries attempt"

    JOBS {
        uuid id PK
        varchar name
        text description
        varchar docker_image
        varchar docker_tag
        jsonb payload
        int priority
        varchar scheduling_strategy
        int max_retries
        varchar retry_policy_type
        varchar status
        uuid assigned_worker_id FK
        varchar correlation_id
        timestamptz created_at
        timestamptz started_at
        timestamptz completed_at
        int last_exit_code
        bigint execution_duration_ms
        timestamptz updated_at
    }

    WORKERS {
        uuid id PK
        varchar name
        varchar host
        int port
        varchar status
        int max_concurrency
        int current_load
        timestamptz registered_at
        timestamptz last_heartbeat_at
        varchar version
    }

    JOB_EXECUTIONS {
        uuid id PK
        uuid job_id FK
        uuid worker_id FK
        int attempt_number
        varchar execution_id
        varchar status
        varchar container_id
        int exit_code
        timestamptz dispatched_at
        timestamptz started_at
        timestamptz completed_at
        bigint duration_ms
        text failure_reason
    }

    JOB_HISTORY {
        bigserial id PK
        uuid job_id FK
        varchar previous_status
        varchar new_status
        text reason
        timestamptz occurred_at
    }

    WORKER_HEARTBEATS {
        bigserial id PK
        uuid worker_id FK
        timestamptz received_at
        int current_load
        int running_containers
        varchar status_at_beat
    }

    WORKER_METRICS {
        bigserial id PK
        uuid worker_id FK
        numeric cpu_usage_pct
        numeric memory_usage_pct
        numeric disk_usage_pct
        int running_containers
        int available_capacity
        timestamptz recorded_at
    }

    EXECUTION_LOGS {
        bigserial id PK
        uuid job_execution_id FK
        text log_chunk
        varchar log_level
        timestamptz logged_at
    }

    RETRY_HISTORY {
        bigserial id PK
        uuid job_id FK
        uuid previous_execution_id FK
        int attempt_number
        varchar failure_reason
        bigint backoff_delay_ms
        timestamptz retried_at
    }
```

## Table-by-Table Rationale

### `jobs`
The core entity — metadata describing a unit of work. **Why it exists**: it's the single source of truth for "what should run and how," decoupled from any particular execution attempt (a job can have multiple `job_executions` across retries). `status` is the current lifecycle state (`QUEUED, ASSIGNED, RUNNING, SUCCEEDED, FAILED, CANCELLED, RETRYING`). `assigned_worker_id` is nullable and only meaningful for the *current* attempt — historical worker assignments live in `job_executions`, not here, so `jobs` never needs updating retroactively.

### `workers`
Registry of known workers and their declared capacity. **Why it exists**: the Scheduler needs a durable record of workers independent of any single heartbeat, so that a scheduler restart doesn't forget which workers exist (though it must still wait for a fresh heartbeat before trusting `status = ONLINE` again — see [Failure Recovery Flow](./05-sequence-flows.md)).

### `job_executions`
One row per execution *attempt* of a job (retries create new rows, never overwrite). **Why it exists**: separating "the job" from "an attempt to run the job" is what makes idempotent retries and accurate history possible — you can always answer "how many times did we try, on which workers, with what outcome" without mutating or losing prior attempts. `execution_id` is the idempotency key a worker uses to detect/reject duplicate dispatch of the same attempt.

### `job_history`
Append-only audit log of every status transition a job goes through. **Why it exists**: `jobs.status` only tells you the *current* state; auditing/debugging ("why did this job take 4 minutes to leave QUEUED?") requires the full transition timeline with timestamps and reasons, which would be lost if we only ever updated `jobs.status` in place.

### `worker_heartbeats`
Append-only log of every heartbeat received. **Why it exists**: `workers.last_heartbeat_at` gives current liveness, but historical heartbeat cadence is needed to diagnose flapping workers, measure network reliability, and reconstruct load-over-time for a worker independent of the `worker_metrics` sampling.

### `worker_metrics`
Time-series resource utilization samples (CPU/mem/disk/containers) per worker. **Why it exists**: kept separate from `worker_heartbeats` because heartbeats are a liveness/coordination signal (small, frequent, drives the OFFLINE timeout), while metrics are a monitoring/dashboard signal (potentially richer payload, feeds charts and utilization %). Conflating them would force every liveness check to carry dashboard-weight data.

### `execution_logs`
Captured `docker logs` output per execution, chunked. **Why it exists**: logs must be queryable/viewable per execution from the frontend without re-fetching them from a (possibly dead) worker or container; storing chunks (rather than one giant text blob) keeps writes streaming-friendly and avoids single-row bloat for long-running jobs.

### `retry_history`
One row per retry attempt, linking back to the execution it retried. **Why it exists**: `job_executions` already has multiple rows per job, but `retry_history` specifically records *why* a retry was triggered and the computed backoff delay — this is what proves/debugs the exponential-backoff policy and prevents runaway retry loops from going unnoticed.

## Index Rationale

| Index | Table | Why |
|---|---|---|
| `idx_jobs_status` | `jobs(status)` | The Scheduler Engine and dashboard constantly filter "all QUEUED jobs" / "all RUNNING jobs" — this is the single hottest query path in the system. |
| `idx_jobs_status_priority_created` | `jobs(status, priority DESC, created_at)` | Composite index directly serving the Priority scheduling strategy's query: next eligible job ordered by priority then age, filtered by status, in one index scan. |
| `idx_jobs_correlation_id` | `jobs(correlation_id)` | Log/trace lookups and support debugging ("find everything for correlation X") must not table-scan. |
| `idx_jobs_assigned_worker` | `jobs(assigned_worker_id)` | Used when a worker goes OFFLINE and the Scheduler needs "all jobs currently assigned to this worker" to requeue them. |
| `idx_workers_status` | `workers(status)` | `WorkerRegistry.eligibleWorkers()` and the health monitor sweep both filter on status every tick. |
| `idx_job_executions_job_id` | `job_executions(job_id)` | Fetching a job's full attempt history (job detail page) is a direct FK lookup. |
| `idx_job_executions_status` | `job_executions(status)` | Dashboard aggregate counts (running/succeeded/failed) and the timeout sweep (find executions RUNNING past their expected window) filter on this. |
| `idx_job_history_job_id_occurred_at` | `job_history(job_id, occurred_at)` | Job detail timeline view needs chronological history per job — composite avoids a sort step. |
| `idx_worker_heartbeats_worker_id_received_at` | `worker_heartbeats(worker_id, received_at DESC)` | "Most recent heartbeat for worker X" and heartbeat-cadence charts both need this ordering; DESC serves "most recent N" without a reverse scan. |
| `idx_worker_metrics_worker_id_recorded_at` | `worker_metrics(worker_id, recorded_at DESC)` | Same rationale as above, for the metrics time-series charts on the Worker Details page. |
| `idx_execution_logs_execution_id_logged_at` | `execution_logs(job_execution_id, logged_at)` | Logs must render in order for a given execution — this is the frontend log viewer's only query pattern. |
| `idx_retry_history_job_id` | `retry_history(job_id)` | Retry timeline on the Job Details page is a direct FK lookup. |

## Foreign Keys & Referential Integrity

- `jobs.assigned_worker_id → workers.id` (`ON DELETE SET NULL` — a deregistered worker shouldn't block deleting stale job rows, but in practice workers are soft-retired, never hard-deleted, once they've executed anything)
- `job_executions.job_id → jobs.id` (`ON DELETE CASCADE`)
- `job_executions.worker_id → workers.id` (`ON DELETE RESTRICT` — preserve execution history even if a worker record is later pruned; prefer soft-delete on `workers`)
- `job_history.job_id → jobs.id` (`ON DELETE CASCADE`)
- `worker_heartbeats.worker_id → workers.id` (`ON DELETE CASCADE`)
- `worker_metrics.worker_id → workers.id` (`ON DELETE CASCADE`)
- `execution_logs.job_execution_id → job_executions.id` (`ON DELETE CASCADE`)
- `retry_history.job_id → jobs.id` (`ON DELETE CASCADE`), `retry_history.previous_execution_id → job_executions.id`

## Normalization Notes

Schema is in 3NF. `payload` on `jobs` is `jsonb` (not normalized into rows) deliberately — it's opaque, job-defined key/value data passed through to the container as env vars/mounted file; the Scheduler never queries *into* it, so there's no normalization benefit, and `jsonb` gives flexible schema-per-job-type without a table explosion.
