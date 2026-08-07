# TaskQ Job: Sleep Simulator

Pure scheduling/concurrency test fixture. Sleeps `payload.durationSeconds` (clamped 5-20s,
random within that range if omitted), then exits `0`. Set `payload.simulateFailure: true` to
make it exit `1` after sleeping instead — used to deliberately exercise the retry flow.

## Build & Run Locally

```bash
docker build -t taskq/sleep-simulator:1.0.0 .
docker run --rm \
  -e JOB_ID=test-job -e EXECUTION_ID=test-exec -e CORRELATION_ID=test-corr \
  -e PAYLOAD_JSON='{"durationSeconds": 5, "simulateFailure": false}' \
  taskq/sleep-simulator:1.0.0
```

## Publish

```bash
docker tag taskq/sleep-simulator:1.0.0 <your-dockerhub-namespace>/sleep-simulator:1.0.0
docker push <your-dockerhub-namespace>/sleep-simulator:1.0.0
```

See [docs/09-docker-jobs.md](../../docs/09-docker-jobs.md) for the full job design and the
contract every TaskQ job follows.
