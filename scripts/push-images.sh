#!/usr/bin/env bash
#
# Retags and pushes all 12 TaskQ images (2 services + 10 jobs) to Amazon ECR.
#
# Run AFTER `terraform apply` has created the repositories:
#
#   ./scripts/push-images.sh "$(terraform -chdir=infra/terraform output -raw ecr_registry_url)"
#
# The instances retry their pulls, so they converge on their own once this finishes.
set -euo pipefail

REGISTRY="${1:-}"
TAG="${TAG:-latest}"
JOB_TAG="${JOB_TAG:-1.0.0}"

if [ -z "$REGISTRY" ]; then
  echo "usage: $0 <ecr-registry-url> " >&2
  echo "  e.g. $0 123456789012.dkr.ecr.ap-south-1.amazonaws.com" >&2
  exit 1
fi

REGION="$(echo "$REGISTRY" | sed -E 's/.*\.dkr\.ecr\.([a-z0-9-]+)\.amazonaws\.com/\1/')"
if [ "$REGION" = "$REGISTRY" ]; then
  echo "could not parse a region out of '$REGISTRY'" >&2
  exit 1
fi

cd "$(dirname "$0")/.."

echo "==> Logging in to $REGISTRY ($REGION)"
aws ecr get-login-password --region "$REGION" | docker login --username AWS --password-stdin "$REGISTRY"

# Service images are built by docker compose, so their local names carry the compose prefix.
declare -a SERVICES=(
  "taskq-distributed-scheduler-scheduler:taskq/scheduler-service"
  "taskq-distributed-scheduler-worker:taskq/worker-service"
)

declare -a JOBS=(
  sleep-simulator image-resizer pdf-generator csv-processor prime-calculator
  compression-util json-validator matrix-multiplier report-generator log-analyzer
)

echo "==> Ensuring service images exist locally"
docker compose build scheduler worker

for pair in "${SERVICES[@]}"; do
  local_name="${pair%%:*}"
  repo="${pair##*:}"
  echo "==> $local_name:latest -> $REGISTRY/$repo:$TAG"
  docker tag "$local_name:latest" "$REGISTRY/$repo:$TAG"
  docker push "$REGISTRY/$repo:$TAG"
done

echo "==> Ensuring job images exist locally"
( cd taskq-jobs && bash build-all.sh )

for job in "${JOBS[@]}"; do
  echo "==> taskq/$job:$JOB_TAG -> $REGISTRY/taskq/$job:$JOB_TAG"
  docker tag "taskq/$job:$JOB_TAG" "$REGISTRY/taskq/$job:$JOB_TAG"
  docker push "$REGISTRY/taskq/$job:$JOB_TAG"
done

echo
echo "All 12 images pushed to $REGISTRY."
echo "Instances retry their pulls every 15s and will converge within ~1 minute."
