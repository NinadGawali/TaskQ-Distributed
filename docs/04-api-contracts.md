# REST API Contracts

All endpoints versioned under `/api/v1`. All responses use a consistent envelope for errors (see bottom). All requests/responses carry `X-Correlation-Id` (generated if absent) propagated through logs.

## Scheduler Service API

### Jobs

**`POST /api/v1/jobs`** — submit a job
```json
// Request
{
  "name": "resize-batch-42",
  "description": "Resize product images batch 42",
  "dockerImage": "taskq/image-resizer",
  "dockerTag": "1.0.0",
  "payload": { "sourceUrl": "s3://bucket/in", "targetWidth": 800 },
  "priority": 5,
  "schedulingStrategy": "LEAST_LOADED",
  "retryPolicy": { "type": "EXPONENTIAL_BACKOFF", "maxRetries": 3, "initialDelayMs": 2000 }
}
// Response 201
{
  "jobId": "8f14e2...",
  "status": "QUEUED",
  "correlationId": "c-91a2...",
  "createdAt": "2026-08-06T10:15:00Z"
}
```

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/jobs?status=&search=&page=&size=&sort=` | List jobs — filter, search, paginate, sort. `search` is a case-insensitive substring match over **name, description and dockerImage**, executed in the database (not over the loaded page) so a match on any page is found. `%` and `_` are escaped and matched literally. |
| `GET` | `/api/v1/jobs/{jobId}` | Job detail incl. current status, assigned worker, timings |
| `GET` | `/api/v1/jobs/{jobId}/executions` | All execution attempts for a job |
| `GET` | `/api/v1/jobs/{jobId}/history` | Full status-transition timeline |
| `GET` | `/api/v1/jobs/{jobId}/logs` | Aggregated logs (paginated by chunk) for latest (or `?executionId=`) attempt |
| `POST` | `/api/v1/jobs/{jobId}/cancel` | Cancel a QUEUED/RUNNING job |
| `DELETE` | `/api/v1/jobs/{jobId}` | Soft-delete a terminal (SUCCEEDED/FAILED/CANCELLED) job record |

### Workers

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/v1/workers/register` | Worker self-registration on startup (see payload below) |
| `POST` | `/api/v1/workers/{workerId}/heartbeats` | Heartbeat + live metrics (every 5s) |
| `GET` | `/api/v1/workers?status=&search=&page=&size=` | List workers with current status/load |
| `GET` | `/api/v1/workers/{workerId}` | Worker detail |
| `GET` | `/api/v1/workers/{workerId}/metrics?from=&to=` | Time-series metrics for charts |
| `POST` | `/api/v1/workers/{workerId}/deregister` | Graceful worker shutdown notice |

```json
// POST /api/v1/workers/register
{
  "name": "worker-1",
  "host": "10.0.2.11",
  "port": 8081,
  "maxConcurrency": 4,
  "version": "1.0.0"
}
// Response 201
{ "workerId": "b2a7...", "status": "ONLINE", "heartbeatIntervalSeconds": 5 }
```

```json
// POST /api/v1/workers/{workerId}/heartbeats
{
  "currentLoad": 2,
  "runningContainers": 2,
  "cpuUsagePct": 34.5,
  "memoryUsagePct": 61.2,
  "diskUsagePct": 22.0,
  "availableCapacity": 2
}
// Response 200 { "acknowledged": true, "serverTime": "2026-08-06T10:15:05Z" }
```

### Internal — Scheduler → Worker (called by SchedulerEngine, not by clients)

**`POST http://{worker}/worker/api/v1/execute`** (Worker Service, see below) — this is the dispatch call.

### Execution Callbacks (Worker → Scheduler)

**`POST /api/v1/jobs/{jobId}/executions/{executionId}/callback`**
```json
{
  "status": "SUCCEEDED",
  "exitCode": 0,
  "startedAt": "2026-08-06T10:15:06Z",
  "completedAt": "2026-08-06T10:15:18Z",
  "containerId": "a1b2c3d4",
  "logs": "processed 40 images...\ndone."
}
```
Idempotency: the Scheduler treats `(jobId, executionId)` as a natural key — a duplicate callback for an already-terminal execution is accepted (200) but ignored for state transition, only logged.

### Metrics / Health / Dashboard

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/metrics` | Aggregate: totals by status, avg exec time, avg queue wait, success/failure rate |
| `GET` | `/api/v1/health` | Liveness/readiness (Spring Actuator-backed) |
| `GET` | `/api/v1/dashboard` | Single aggregate payload for the dashboard landing page |
| `GET` | `/api/v1/logs?jobId=&correlationId=&executionId=&workerId=&logLevel=&page=&size=` | Cross-cutting log search. Every filter is optional and combines with AND; results are newest-first and paginated (max `size` 200). Ordering is fixed, so no `sort` parameter is accepted. |

```json
// GET /api/v1/logs?correlationId=c-5f5b9a8e-…
{
  "content": [{
    "id": 1,
    "jobId": "8bbb318f-…", "jobName": "logs-verification",
    "executionId": "e7c1-…", "attemptNumber": 1,
    "workerId": "30f40afb-…", "containerId": "2da34a2f93d2",
    "correlationId": "c-5f5b9a8e-…",
    "logLevel": "INFO",
    "content": "[2026-08-07T05:15:48Z] Log Analyzer starting…",
    "loggedAt": "2026-08-07T05:15:53Z"
  }],
  "totalElements": 1, "totalPages": 1, "number": 0, "size": 50
}
```

**Log capture and storage.** Container output arrives on the execution callback and is split
into ≤4000-character chunks on line boundaries (never mid-line), one `execution_logs` row per
chunk — see docs/03-database-design.md for why chunking rather than one large `TEXT` value.

`logLevel` is **best-effort**. The worker captures stdout and stderr merged into one stream
(`docker logs` with both attached), so the stream itself carries no severity; the level is
inferred from content markers (`ERROR`, `WARN`, `Exception`, …). A job whose *output legitimately
contains* those words — the Log Analyzer being the obvious case — will be labelled `ERROR`
even on a successful run. Treat it as a display hint, never as control flow; the authoritative
success signal is the execution's exit code.

```json
// GET /api/v1/dashboard (excerpt)
{
  "totals": { "queued": 12, "running": 3, "succeeded": 480, "failed": 9, "cancelled": 2 },
  "queueSize": 12,
  "workers": { "online": 2, "offline": 0, "utilizationPct": 62.5 },
  "successRatePct": 98.2,
  "avgExecutionTimeMs": 8340,
  "avgQueueWaitMs": 1120,
  "activeStrategy": "LEAST_LOADED",
  "recentActivity": [ { "type": "JOB_SUCCEEDED", "jobId": "...", "at": "..." } ]
}
```

## Worker Service API

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/worker/api/v1/execute` | Scheduler dispatches a job execution (see below) |
| `POST` | `/worker/api/v1/executions/{executionId}/cancel` | Scheduler requests cancellation |
| `GET` | `/worker/api/v1/executions/{executionId}` | Current status of a specific execution on this worker |
| `GET` | `/worker/api/v1/health` | Liveness/readiness |

```json
// POST /worker/api/v1/execute
{
  "jobId": "8f14e2...",
  "executionId": "e7c1...",
  "attemptNumber": 1,
  "dockerImage": "taskq/image-resizer",
  "dockerTag": "1.0.0",
  "payload": { "sourceUrl": "s3://bucket/in", "targetWidth": 800 },
  "correlationId": "c-91a2..."
}
// Response 202 Accepted
{ "accepted": true, "workerId": "b2a7...", "acceptedAt": "2026-08-06T10:15:05Z" }
// Response 409 Conflict — pool at capacity, worker rejects; Scheduler requeues
{ "accepted": false, "reason": "AT_CAPACITY" }
```

Worker capacity checks happen **before** accept (worker enforces its own `ExecutorService` bound as a last line of defense even though the Scheduler's `WorkerRegistry` should already have excluded it) — belt-and-suspenders against race conditions between two near-simultaneous scheduling ticks.

## Standard Error Envelope

```json
{
  "timestamp": "2026-08-06T10:15:00Z",
  "status": 400,
  "error": "VALIDATION_ERROR",
  "message": "dockerImage must not be blank",
  "correlationId": "c-91a2...",
  "path": "/api/v1/jobs"
}
```

## Pagination / Filtering Convention

All list endpoints accept `page` (0-based), `size` (default 20, max 100), `sort` (`field,asc|desc`, repeatable), and resource-specific filters as query params. Responses use Spring's standard `Page<T>` shape: `{ content: [...], totalElements, totalPages, number, size }`.
