# Sequence Diagrams — Core Flows

## 1. Worker Registration Flow

```mermaid
sequenceDiagram
    participant EC2 as Worker EC2 (user-data)
    participant WorkerApp as Worker Service
    participant Sched as Scheduler API
    participant DB as PostgreSQL
    participant Reg as WorkerRegistry (in-memory)

    EC2->>WorkerApp: systemd start taskq-worker.service
    WorkerApp->>WorkerApp: ApplicationReadyEvent
    WorkerApp->>WorkerApp: detect maxConcurrency (config or CPU cores)
    WorkerApp->>Sched: POST /api/v1/workers/register {name, host, port, maxConcurrency, version}
    Sched->>DB: INSERT INTO workers (status=ONLINE, registered_at=now())
    Sched->>Reg: register(WorkerSnapshot)
    Sched-->>WorkerApp: 201 {workerId, heartbeatIntervalSeconds: 5}
    WorkerApp->>WorkerApp: store workerId, start HeartbeatPublisher @Scheduled(5s)
```

If registration fails (Scheduler unreachable), the Worker retries with capped exponential backoff (`1s, 2s, 4s, ... max 30s`) and does not start accepting `/execute` calls until registered — an unregistered worker is invisible to the Scheduler and must not silently accept work it can't be tracked for.

## 2. Heartbeat Flow

```mermaid
sequenceDiagram
    participant HB as HeartbeatPublisher (Worker)
    participant RM as ResourceMonitor
    participant Sched as Scheduler API
    participant Reg as WorkerRegistry
    participant DB as PostgreSQL

    loop every 5s
        HB->>RM: sample CPU/mem/disk/containers
        HB->>Sched: POST /workers/{id}/heartbeats {load, cpu, mem, disk, capacity}
        Sched->>Reg: updateHeartbeat(workerId, metrics)
        Sched->>DB: INSERT worker_heartbeats; INSERT worker_metrics; UPDATE workers.last_heartbeat_at
        Sched-->>HB: 200 {acknowledged: true}
    end

    par independent sweep
        loop every 5s
            Sched->>Reg: findStale(now - lastHeartbeat > 15s)
            alt worker exceeded timeout
                Sched->>Reg: markOffline(workerId)
                Sched->>DB: UPDATE workers SET status=OFFLINE
                Sched->>DB: SELECT jobs WHERE assigned_worker_id = workerId AND status IN (ASSIGNED, RUNNING)
                Sched->>Sched: requeue those jobs (see Failure Recovery Flow)
            end
        end
    end
```

Timeout default: 3 missed heartbeats (15s) before OFFLINE — configurable via `taskq.scheduler.heartbeat.timeout-seconds`. This is deliberately independent of the heartbeat-receiving request path: `WorkerHealthMonitor` is its own `@Scheduled` sweep, not something triggered inline by heartbeat processing, so a burst of heartbeats never delays the offline sweep and vice versa.

## 3. Scheduling & Execution Flow

```mermaid
sequenceDiagram
    participant Engine as SchedulerEngine
    participant Queue as JobQueue
    participant Strategy as Active Strategy
    participant Reg as WorkerRegistry
    participant DB as PostgreSQL
    participant WC as WorkerClient
    participant Worker

    Engine->>Queue: dequeue() [blocks until job available]
    Queue-->>Engine: QueuedJob(jobId)
    Engine->>DB: load Job by id
    Engine->>Reg: eligibleWorkers()
    Reg-->>Engine: List<WorkerSnapshot> (ONLINE, capacity > 0)
    alt no eligible workers
        Engine->>Queue: enqueue(jobId) [re-queue, with delay]
    else workers available
        Engine->>Strategy: selectWorker(job, eligibleWorkers)
        Strategy-->>Engine: WorkerSnapshot
        Engine->>DB: INSERT job_executions (attempt_number, execution_id, status=DISPATCHED)
        Engine->>DB: UPDATE jobs SET status=ASSIGNED, assigned_worker_id
        Engine->>WC: dispatch(worker, executionRequest)
        WC->>Worker: POST /worker/api/v1/execute
        alt worker accepts (202)
            Worker-->>WC: {accepted: true}
            Engine->>Reg: incrementLoad(workerId)
        else worker rejects (409 AT_CAPACITY) or unreachable
            Worker-->>WC: {accepted: false} / timeout
            Engine->>DB: UPDATE job_executions SET status=DISPATCH_FAILED
            Engine->>Queue: enqueue(jobId) [retry dispatch, different worker next tick]
        end
    end
```

Execution on the worker side, and status callbacks back to the Scheduler, are shown in the High-Level Design [Request Flow](./01-high-level-design.md#request-flow-job-submission--completion).

## 4. Retry Flow (Exponential Backoff)

```mermaid
sequenceDiagram
    participant Worker
    participant Sched as Scheduler API
    participant RetrySvc as RetryService
    participant DB
    participant Queue as JobQueue

    Worker->>Sched: callback {status: FAILED, exitCode: 1}
    Sched->>DB: UPDATE job_executions SET status=FAILED, failure_reason
    Sched->>RetrySvc: evaluate(job, execution)
    RetrySvc->>DB: SELECT count(*) FROM job_executions WHERE job_id = ?
    alt attempts < job.maxRetries
        RetrySvc->>RetrySvc: delay = min(initialDelayMs * 2^(attempt-1), maxDelayMs) [+ jitter]
        RetrySvc->>DB: INSERT retry_history {attempt_number, failure_reason, backoff_delay_ms}
        RetrySvc->>DB: UPDATE jobs SET status=RETRYING
        RetrySvc->>Queue: scheduleDelayed(jobId, delay)
        Queue-->>Queue: after delay, becomes visible to dequeue()
        Note over Queue: job re-enters normal Scheduling Flow as a NEW attempt<br/>with a NEW execution_id (idempotency preserved)
    else attempts >= job.maxRetries
        RetrySvc->>DB: UPDATE jobs SET status=FAILED, completed_at=now()
        RetrySvc->>DB: INSERT job_history {new_status: FAILED, reason: 'max retries exhausted'}
    end
```

`initialDelayMs` and `maxDelayMs` come from the job's `retryPolicy`; jitter (±20%) prevents synchronized retry storms across many jobs that failed at the same time (e.g., during a brief worker outage).

## 5. Failure Recovery Flow

### 5a. Worker Crash Mid-Execution

```mermaid
sequenceDiagram
    participant Monitor as WorkerHealthMonitor
    participant DB
    participant RetrySvc as RetryService
    participant Queue

    Note over Monitor: worker-1 misses 3 heartbeats
    Monitor->>DB: UPDATE workers SET status=OFFLINE
    Monitor->>DB: SELECT job_executions WHERE worker_id=worker-1 AND status IN (DISPATCHED, RUNNING)
    loop for each orphaned execution
        Monitor->>DB: UPDATE job_executions SET status=ORPHANED, failure_reason='worker offline'
        Monitor->>RetrySvc: evaluate(job, execution)
        Note over RetrySvc: same retry-or-fail decision as Retry Flow above
    end
```

The Scheduler never assumes a container is actually dead just because the worker stopped heartbeating — it only knows it lost *visibility*. The execution is marked `ORPHANED` (not `FAILED`) precisely to distinguish "we don't know" from "we know it failed," which matters for idempotency: if the worker comes back online, it reports its actual container state on re-registration (see 5c), so the Scheduler can reconcile rather than blindly double-run.

### 5b. Scheduler Restart

```mermaid
sequenceDiagram
    participant Sched as Scheduler (restarting)
    participant DB
    participant Queue as JobQueue (in-memory, empty on boot)
    participant Reg as WorkerRegistry (in-memory, empty on boot)

    Sched->>Sched: ApplicationReadyEvent
    Sched->>DB: SELECT jobs WHERE status IN (QUEUED, RETRYING)
    Sched->>Queue: enqueue each (rebuild in-memory queue from durable state)
    Sched->>DB: SELECT jobs WHERE status IN (ASSIGNED, RUNNING)
    Note over Sched: these were mid-flight when scheduler died —<br/>treat as ORPHANED, same as worker crash path
    Sched->>DB: UPDATE those jobs' job_executions SET status=ORPHANED
    Sched->>Sched: RetryService.evaluate() for each
    Note over Reg: registry starts empty; workers are NOT assumed online —<br/>each worker's next heartbeat (within 5s) re-populates the registry
```

This is why the queue and registry are allowed to be in-memory (V1 constraint) rather than durable: **PostgreSQL is the durable source of truth**; the in-memory structures are always fully reconstructable from it plus fresh heartbeats. This is the same design principle Kubernetes uses (etcd is truth, scheduler cache is a rebuildable projection).

### 5c. Worker Reconnect Reconciliation

```mermaid
sequenceDiagram
    participant Worker as Worker (recovered)
    participant Sched
    participant DB

    Worker->>Sched: POST /workers/register (re-register; same host, new instance or restarted process)
    Sched->>DB: check for existing worker row by host+port
    Sched->>DB: UPDATE workers SET status=ONLINE, registered_at=now()
    Worker->>Worker: query local Docker Engine: docker ps --filter label=taskq.executionId
    Worker->>Sched: for each still-running container found, POST executions/{id}/callback {status: RUNNING} (reconciliation)
    Sched->>DB: if execution was ORPHANED and worker reports it's actually still RUNNING, reconcile status back to RUNNING (do not double-dispatch)
    Note over Worker: for containers NOT found (worker process restarted, containers lost),<br/>worker does nothing further — Scheduler's RetryService already handled it as ORPHANED->retry/fail
```

Idempotency guarantee: a job can only ever be double-executed if the Scheduler dispatches the *same* `execution_id` twice to two different workers concurrently — this is structurally prevented because dispatch and `job_executions` row creation happen atomically within `SchedulerEngine`'s single-threaded scheduling loop (V1: one Scheduler instance, no concurrent dispatch threads for the same job).

## 6. Job Cancellation Flow

```mermaid
sequenceDiagram
    participant Client
    participant Sched
    participant DB
    participant Worker

    Client->>Sched: POST /jobs/{id}/cancel
    alt job status == QUEUED
        Sched->>DB: UPDATE jobs SET status=CANCELLED
        Note over Sched: job never leaves the queue meaningfully;<br/>SchedulerEngine checks status=CANCELLED before dispatch and skips it
    else job status == RUNNING
        Sched->>DB: fetch assigned worker + execution
        Sched->>Worker: POST /executions/{id}/cancel
        Worker->>Worker: docker stop <containerId>
        Worker->>Sched: callback {status: CANCELLED, exitCode: null}
        Sched->>DB: UPDATE jobs SET status=CANCELLED
    end
    Sched-->>Client: 200 {status: CANCELLED}
```
