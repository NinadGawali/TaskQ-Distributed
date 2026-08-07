#!/usr/bin/env bash
# Builds (and optionally pushes) every TaskQ job image.
#
#   ./build-all.sh                       # build locally as taskq/<job>:1.0.0
#   NAMESPACE=youruser ./build-all.sh     # build as youruser/<job>:1.0.0
#   NAMESPACE=youruser PUSH=1 ./build-all.sh   # ...and push to DockerHub
#
# Jobs are built in parallel batches — each is an independent Maven-in-Docker build with no
# shared state, so there is nothing to serialise.
set -uo pipefail

cd "$(dirname "$0")"

NAMESPACE="${NAMESPACE:-taskq}"
TAG="${TAG:-1.0.0}"
PUSH="${PUSH:-0}"
PARALLEL="${PARALLEL:-3}"

JOBS=(
  sleep-simulator
  image-resizer
  pdf-generator
  csv-processor
  prime-calculator
  compression-util
  json-validator
  matrix-multiplier
  report-generator
  log-analyzer
)

build_one() {
  local job=$1
  local image="$NAMESPACE/$job:$TAG"
  if docker build -q -t "$image" "$job" > "/tmp/taskq-build-$job.log" 2>&1; then
    if [ "$PUSH" = "1" ]; then
      if docker push "$image" >> "/tmp/taskq-build-$job.log" 2>&1; then
        echo "PUSHED  $image"
      else
        echo "PUSHFAIL $image (see /tmp/taskq-build-$job.log)"
        return 1
      fi
    else
      echo "BUILT   $image"
    fi
  else
    echo "FAILED  $image (see /tmp/taskq-build-$job.log)"
    return 1
  fi
}

failures=0
batch=()
for job in "${JOBS[@]}"; do
  build_one "$job" &
  batch+=($!)
  if [ "${#batch[@]}" -ge "$PARALLEL" ]; then
    for pid in "${batch[@]}"; do wait "$pid" || failures=$((failures+1)); done
    batch=()
  fi
done
for pid in "${batch[@]}"; do wait "$pid" || failures=$((failures+1)); done

echo
if [ "$failures" -eq 0 ]; then
  echo "All ${#JOBS[@]} job images completed successfully."
else
  echo "$failures of ${#JOBS[@]} job image(s) failed."
  exit 1
fi
