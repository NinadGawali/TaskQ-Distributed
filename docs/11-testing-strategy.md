# Testing Strategy

## Layer-to-Tool Mapping

| Layer | Tool | Approach |
|---|---|---|
| Repositories | `@DataJpaTest` + Testcontainers PostgreSQL | Real SQL against a real (containerized) Postgres, not H2 — catches `jsonb`/index/constraint issues H2 would hide. Verifies every custom query method and index-backed query from [03-database-design.md](./03-database-design.md) returns correct rows. |
| Strategies | Plain JUnit 5 | Pure functions ([06-scheduling-algorithms.md](./06-scheduling-algorithms.md)) — no Spring context needed. Table-driven tests: given a `List<WorkerSnapshot>` fixture, assert selection. Includes edge cases: empty list, single worker, all workers at equal load (tie-breaking), worker list changing between calls (Round Robin drift). |
| Services | JUnit 5 + Mockito | Mock `JobRepository`, `JobQueue`, `WorkerRegistry`. Verify orchestration: correct repository calls, correct status transitions, correct events published. |
| Scheduler Engine | JUnit 5 + Mockito, plus a small `@SpringBootTest` slice | Mock `JobQueue`/`WorkerClient`/`WorkerRegistry` to assert a full dequeue→select→dispatch cycle calls the right collaborators in the right order, including the no-eligible-workers and dispatch-rejected branches from [05-sequence-flows.md](./05-sequence-flows.md#3-scheduling--execution-flow). |
| Controllers | `@WebMvcTest` + MockMvc | Request validation (`@Valid` rejects bad payloads with 400 + correct error envelope), correct service delegation, correct HTTP status mapping — no real Spring context/DB. |
| Worker Docker Execution | JUnit 5 + Testcontainers (Docker-in-Docker or host Docker socket) | Runs `DockerExecutor` against a real lightweight test image (`taskq/sleep-simulator`, chosen deliberately per [09-docker-jobs.md](./09-docker-jobs.md) for having no external deps) to verify pull/run/logs/rm and exit-code capture actually work against a real Docker Engine, not a mock. |
| End-to-End | `@SpringBootTest(webEnvironment=RANDOM_PORT)` across both services + Testcontainers Postgres + Testcontainers Docker | Full flow: submit job via REST → scheduler assigns → worker executes `sleep-simulator` → callback → job reaches SUCCEEDED. One test class per major flow (happy path, retry-on-failure, worker-offline-mid-execution). |
| REST Contract | Spring MVC integration tests + OpenAPI schema validation | Assert responses conform to the documented contracts in [04-api-contracts.md](./04-api-contracts.md) so frontend and backend can't silently drift. |

## What Each Test Suite Proves

- **Repository tests** prove the schema and indexes in [03-database-design.md](./03-database-design.md) actually support the query patterns the app needs — an index that "should" help but isn't hit by the generated query is a real bug this layer catches.
- **Strategy tests** prove scheduling fairness/correctness claims from [06-scheduling-algorithms.md](./06-scheduling-algorithms.md) (e.g., Least Loaded genuinely picks the lowest-ratio worker under 10 randomized worker-list fixtures, not just one hand-picked example).
- **Scheduler Engine tests** prove the [Scheduling & Execution Flow](./05-sequence-flows.md#3-scheduling--execution-flow) and its failure branches (no workers, dispatch rejected) behave exactly as diagrammed — the sequence diagram is a testable spec, not just documentation.
- **Retry tests** prove exponential backoff math (`min(initial * 2^(n-1), max)` + jitter bounds) and that a job stops retrying exactly at `maxRetries`, never one attempt more or fewer.
- **Idempotency tests** prove a duplicate callback for an already-terminal `(jobId, executionId)` is accepted but does not mutate state twice or double-count in history — directly testing the guarantee claimed in [04-api-contracts.md](./04-api-contracts.md#execution-callbacks-worker--scheduler).
- **Worker Docker execution tests** prove exit codes propagate correctly for both success and the intentional failure-injection paths described per job in [09-docker-jobs.md](./09-docker-jobs.md).
- **E2E tests** prove the whole system as deployed (two services + real Postgres + real Docker) behaves as the architecture promises, independent of any single layer's mocks being wrong in a way that happens to cancel out.

## Failure-Path Coverage (Explicit, Not Incidental)

Every failure mode named in the spec gets at least one dedicated test:

| Failure Mode | Test |
|---|---|
| Worker Crash | Simulate a worker that stops heartbeating mid-execution; assert `WorkerHealthMonitor` marks it OFFLINE and the execution becomes `ORPHANED` → retried, per [Failure Recovery Flow 5a](./05-sequence-flows.md#5a-worker-crash-mid-execution). |
| Scheduler Restart | Boot a scheduler against a Postgres pre-seeded with `QUEUED`/`ASSIGNED` jobs; assert the queue is rebuilt and orphaned executions are reconciled, per [5b](./05-sequence-flows.md#5b-scheduler-restart). |
| Job Retry | Force a job to fail N times; assert exactly `maxRetries` attempts, correct backoff delays recorded in `retry_history`, final status `FAILED` on exhaustion. |
| Worker Timeout | Heartbeat gap > timeout; assert OFFLINE transition and exclusion from `eligibleWorkers()`. |
| Docker Failure | `docker pull` fails (bad image tag); assert execution marked `FAILED` with a clear `failure_reason`, retried per policy. |
| Container Crash | Non-zero exit code from a real container run; assert exit code + logs captured and propagated via callback. |
| Duplicate Dispatch | Same `execution_id` POSTed to `/execute` twice; assert the second is rejected/no-op, not double-run. |

## Coverage Targets

`scheduler` and `strategy` packages (the core distributed-systems logic and the project's primary teaching value): >90% line coverage, branch coverage on every failure/edge path above. `controller`/`dto` packages: contract-focused, not line-count-focused. No coverage target is chased for its own sake — a test that doesn't assert a meaningful invariant from this document is not written just to move a percentage.

## Tooling

JUnit 5, Mockito, AssertJ (fluent assertions), Testcontainers (`postgresql`, generic container for worker Docker tests), Spring Boot Test slices (`@WebMvcTest`, `@DataJpaTest`, `@SpringBootTest`), `spring-restdocs` or OpenAPI schema diffing for contract tests, JaCoCo for coverage reporting.
