# Frontend Design

## Stack

Next.js (React, App Router) + TypeScript. Server-rendered shell for fast first paint on operational pages, client-side data fetching (polling, later swappable for SSE/WebSocket — see [Future Extensibility](./12-future-extensibility.md)) for live-updating widgets. Styling: Tailwind CSS + a small component set (tables, badges, charts) — visually modeled on Kubernetes Dashboard / Nomad UI: dense information tables, status-colored badges, left nav, minimal chrome.

## Information Architecture

```
/                      Dashboard (landing) — GET /api/v1/dashboard
/jobs                  Jobs list — GET /api/v1/jobs (filter/search/paginate/sort)
/jobs/submit           Submit Job form — POST /api/v1/jobs
/jobs/[jobId]          Job Details — GET /api/v1/jobs/{id}, /executions, /history, /logs
/workers               Workers list — GET /api/v1/workers
/workers/[workerId]    Worker Details — GET /api/v1/workers/{id}, /metrics
/metrics                Metrics / charts — GET /api/v1/metrics
/history                 Execution History (cross-job) — GET /api/v1/jobs?status=terminal...
/logs                     Log search — GET /api/v1/logs?correlationId=...
/settings                 Client-side prefs: poll interval, default strategy display, theme
```

## Page-by-Page

### Dashboard
Top row of stat tiles: Total/Queued/Running/Succeeded/Failed/Cancelled Jobs, Current Queue Size, Running Containers, Success Rate, Failure Rate. Second row: Worker Availability (online/offline count), Worker Utilization %, Active Scheduling Strategy. Charts: Job Timeline (stacked area, jobs by status over time), Avg Execution Time & Avg Queue Wait Time (line charts), CPU/Memory/Disk usage across workers (grouped bars). Recent Activity feed (last N status transitions, from `job_history`, newest first). Auto-refreshes on a poll interval (default 5s, matching heartbeat cadence — configurable in Settings).

### Submit Job
Form fields exactly matching the `POST /api/v1/jobs` contract: Name, Description, Docker Image, Docker Tag, Priority (numeric or Low/Med/High mapped to a range), Payload (JSON editor with validation), Retry Policy (type + max retries + initial delay), Scheduling Strategy (dropdown: default/First Available/Round Robin/Least Loaded/Priority). Client-side validation mirrors backend `@Valid` constraints so errors surface before submit, not just after a 400.

### Jobs (list)
Table: Name, Status (badge), Priority, Assigned Worker, Created, Duration, Actions (View / Cancel). Search box (name/description), status filter chips, priority sort, pagination controls — direct mapping to the `GET /api/v1/jobs` query params in [04-api-contracts.md](./04-api-contracts.md).

### Job Details
Header: name, status badge, correlation ID (copyable), current/assigned worker link. Tabs: **Overview** (all Job entity fields), **Executions** (table of attempts — worker, exit code, duration, status), **History** (timeline of status transitions from `job_history`), **Logs** (log viewer, tailing if RUNNING, static if terminal), **Retries** (from `retry_history` — attempt #, backoff delay, failure reason).

### Workers (list)
Table: Name, Status (ONLINE/OFFLINE badge), Current Load / Max Concurrency (progress bar), CPU/Mem/Disk %, Last Heartbeat (relative time, e.g. "3s ago" — turns red approaching the offline timeout).

### Worker Details
Header: name, host:port, status, registered-at. Live gauges: CPU/Memory/Disk %. Time-series charts (from `worker_metrics`): load over time, resource usage over time. Running executions table (jobs currently on this worker). Heartbeat history sparkline.

### Metrics
Deeper version of Dashboard's charts: filterable by time range, exportable. Per-strategy breakdown if strategy was changed over time (which strategy handled which jobs).

### Execution History
Cross-job, terminal-state-only table (SUCCEEDED/FAILED/CANCELLED) — the audit/reporting view, distinct from the live-focused Jobs list.

### Logs
Global structured log search by Correlation ID / Execution ID / Worker ID / Container ID — hits `GET /api/v1/logs`.

### Settings
Client-only: poll interval, dark/light theme, default page size. No backend writes.

## Data Fetching Pattern

```
useSWR(key, fetcher, { refreshInterval: pollIntervalMs })
```

SWR (or React Query) with polling is the V1 real-time mechanism — deliberately simple, matching the REST-only V1 constraint. `refreshInterval` is a per-page constant tuned to data volatility: Dashboard/Workers 5s (matches heartbeat cadence), Job Details logs 2s while RUNNING, static once terminal, Metrics 15s. This is explicitly the first thing to swap for a push-based mechanism (SSE/WebSocket) in V2 — see [12-future-extensibility.md](./12-future-extensibility.md) — without changing page structure, since components already re-render on any data change regardless of *how* that change arrives.

## Component Reuse

`StatusBadge` (maps `JobStatus`/`WorkerStatus`/`ExecutionStatus` enum values to consistent colors across every page — single source of truth for status → color mapping, not per-page hardcoding), `DataTable` (search/sort/paginate wrapper used by Jobs/Workers/History), `TimeAgo`, `JsonViewer` (payload display/edit), `LogViewer` (monospace, auto-scroll, level-colored), `MetricChart` (thin wrapper around a charting lib for the repeated time-series pattern).

## API Client

A single typed client module (`lib/api/taskq-client.ts`) generated or hand-written from the OpenAPI spec the Scheduler exposes via springdoc — one source of truth for request/response shapes, avoiding drift between backend DTOs and frontend types.
