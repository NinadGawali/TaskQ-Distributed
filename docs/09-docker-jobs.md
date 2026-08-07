# Docker Job Design

Each job is an independent, lightweight Java application (Java 21, minimal deps — plain `java` or a slim framework, no Spring Boot needed at this size) packaged as its own Docker image, pushed to DockerHub under the `taskq/` namespace. Workers treat every job identically: `docker pull <image>:<tag>` → `docker run` with env vars → `docker logs` → `docker rm`. No job-specific logic exists in the Worker or Scheduler — this is what proves the platform is genuinely generic.

## Payload Contract

Every job container receives its payload as environment variables (simple key/value payloads) or a mounted JSON file at `/data/payload.json` (for structured/larger payloads) — the Worker decides which based on payload size, both are supported so job authors can pick what's natural for their job. Every job **must**:

- Exit `0` on success, non-zero on failure (this is the only success/failure signal the Worker trusts — no parsing stdout for magic strings).
- Write progress/result info to stdout/stderr (captured via `docker logs`, stored in `execution_logs`).
- Read `JOB_ID`, `EXECUTION_ID`, `CORRELATION_ID` env vars (injected by the Worker for every job, regardless of type) and include them in log lines, so logs are traceable end-to-end.
- Complete within a bounded time (jobs below are designed for 5-20s); the Worker enforces a hard timeout (`docker stop` + mark FAILED) beyond `job.timeoutSeconds` (default 60s) as a safety net.

## The 10 Jobs

| # | Job | Image | What it does | Duration | Simulated failure mode |
|---|---|---|---|---|---|
| 1 | **Image Resizer** | `taskq/image-resizer` | Downloads an image from `payload.sourceUrl`, resizes to `payload.targetWidth`, writes to `/output` | 5-15s | ~10% chance: corrupt/unreachable source URL → non-zero exit |
| 2 | **PDF Generator** | `taskq/pdf-generator` | Renders `payload.htmlContent` (or template) to a PDF via a lightweight Java PDF lib | 6-18s | ~8% chance: malformed template → exception, exit 1 |
| 3 | **CSV Processor** | `taskq/csv-processor` | Parses a CSV from `payload.csvUrl`, computes aggregates (sum/avg per column), writes JSON result | 5-12s | ~10% chance: schema mismatch (missing expected column) → exit 1 |
| 4 | **Prime Number Calculator** | `taskq/prime-calculator` | Computes all primes up to `payload.limit` via sieve; CPU-bound, deliberately unoptimized to hit the target duration | 8-20s | ~5% chance: `payload.limit` exceeds a sanity bound → exit 2 (guards against pathological input) |
| 5 | **Compression Utility** | `taskq/compression-util` | Compresses a mounted directory/file to `.zip` or `.tar.gz` per `payload.format` | 5-14s | ~8% chance: unsupported format value → exit 1 |
| 6 | **JSON Validator** | `taskq/json-validator` | Validates `payload.jsonDocument` against a JSON Schema at `payload.schemaUrl` | 5-10s | ~15% chance (intentionally higher — this job's *purpose* is to fail on invalid input): validation failure → exit 1 with violation list in logs |
| 7 | **Matrix Multiplication** | `taskq/matrix-multiplier` | Multiplies two `payload.size x payload.size` random matrices; CPU-bound scaling knob via matrix size | 6-20s | ~5% chance: `size` too large for allotted memory → `OutOfMemoryError`, exit 1 |
| 8 | **Report Generator** | `taskq/report-generator` | Aggregates mock metrics into a formatted text/HTML report | 5-15s | ~7% chance: missing required payload field → exit 1 |
| 9 | **Log Analyzer** | `taskq/log-analyzer` | Scans a mounted log file for error patterns (`payload.pattern`), outputs match counts/lines | 6-16s | ~8% chance: pattern is invalid regex → exit 1 |
| 10 | **Sleep Simulator** | `taskq/sleep-simulator` | Sleeps `payload.durationSeconds` (clamped 5-20s), then exits 0 — pure scheduling/concurrency test fixture, no real work | 5-20s (exact, per payload) | ~10% chance (via `payload.simulateFailure: true`): exits 1 after sleeping — used deliberately in tests to exercise the retry flow on demand |

`Sleep Simulator` is the first job to implement and the one used for the MVP end-to-end validation slice (Scheduler + 1 Worker + this job, before building the other 9) because it has no external dependencies (no image/CSV/PDF libs) and its failure/duration are directly controllable via payload — ideal for deterministic integration tests of the scheduling and retry flows.

## Repository Layout (per job)

```
taskq-jobs/sleep-simulator/
├── Dockerfile
├── pom.xml (or build.gradle) — minimal, Java 21, no Spring
├── src/main/java/taskq/jobs/sleepsimulator/Main.java
└── README.md
```

```dockerfile
# Dockerfile pattern shared across all 10 jobs
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/app.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
```

Each job's `Main.java` reads env vars (`JOB_ID`, `EXECUTION_ID`, `CORRELATION_ID`, plus job-specific payload vars or `/data/payload.json`), does its work, logs structured lines (`[correlationId] message`), and calls `System.exit(code)` explicitly — never relying on default JVM exit behavior, so failure injection paths are deterministic and testable independent of the Scheduler/Worker.

## Worker-Side Execution Contract

```bash
docker run --rm \
  --name taskq-exec-${executionId} \
  --label taskq.jobId=${jobId} \
  --label taskq.executionId=${executionId} \
  -e JOB_ID=${jobId} -e EXECUTION_ID=${executionId} -e CORRELATION_ID=${correlationId} \
  -e PAYLOAD_JSON='<escaped payload>' \
  -v /tmp/taskq/${executionId}:/data:ro \
  --memory=256m --cpus=0.5 \
  taskq/${dockerImage}:${dockerTag}
```

Resource limits (`--memory`, `--cpus`) are set per execution from job config (default conservative caps) so one runaway job (e.g., Matrix Multiplication with an oversized `payload.size`) cannot starve other concurrent jobs on the same worker — this is what makes the Worker's `ExecutorService` concurrency bound meaningful rather than just a thread-count limit with no resource backing.

The `taskq.executionId` label is what `docker ps --filter label=taskq.executionId=<id>` uses during [Worker Reconnect Reconciliation](./05-sequence-flows.md#5c-worker-reconnect-reconciliation) after a worker process restart.
