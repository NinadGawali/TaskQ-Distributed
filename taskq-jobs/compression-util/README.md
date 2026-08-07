# TaskQ Job: Compression Utility

Compresses generated payload data to GZIP or ZIP and reports the compression ratio.

## Build & Run Locally

```bash
docker build -t taskq/compression-util:1.0.0 .
docker run --rm \
  -e JOB_ID=test-job -e EXECUTION_ID=test-exec -e CORRELATION_ID=test-corr \
  -e PAYLOAD_JSON='{}' \
  taskq/compression-util:1.0.0
```

See [docs/09-docker-jobs.md](../../docs/09-docker-jobs.md) for the payload contract, the
simulated-failure behaviour, and the contract every TaskQ job follows (exit 0 on success,
non-zero on failure; JOB_ID / EXECUTION_ID / CORRELATION_ID injected by the Worker).
