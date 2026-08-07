# TaskQ Job: Prime Number Calculator

Computes all primes up to a limit with a deliberately unoptimised sieve (CPU-bound).

## Build & Run Locally

```bash
docker build -t taskq/prime-calculator:1.0.0 .
docker run --rm \
  -e JOB_ID=test-job -e EXECUTION_ID=test-exec -e CORRELATION_ID=test-corr \
  -e PAYLOAD_JSON='{}' \
  taskq/prime-calculator:1.0.0
```

See [docs/09-docker-jobs.md](../../docs/09-docker-jobs.md) for the payload contract, the
simulated-failure behaviour, and the contract every TaskQ job follows (exit 0 on success,
non-zero on failure; JOB_ID / EXECUTION_ID / CORRELATION_ID injected by the Worker).
