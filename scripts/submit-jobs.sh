#!/usr/bin/env bash
#
# Submit many TaskQ jobs at once — for exercising concurrency limits, worker distribution,
# queue depth and the retry path under load.
#
#   ./scripts/submit-jobs.sh -n 20 --watch
#   ./scripts/submit-jobs.sh -n 50 -a http://13.207.248.90:8080 -c 10 --watch
#   ./scripts/submit-jobs.sh -n 10 -j prime-calculator -s ROUND_ROBIN -d 8
#   ./scripts/submit-jobs.sh -n 20 -f 30 --watch      # 30% deliberately fail, to see retries
#
# Defaults to the local docker-compose stack. Set TASKQ_API (or -a) to target AWS.
set -uo pipefail

API="${TASKQ_API:-http://localhost:8080}"
COUNT=10
CONCURRENCY=5
JOB_IMAGE=""          # empty => pick a random job type per submission
STRATEGY=""           # empty => let the server use its configured default
DURATION=5
FAIL_PERCENT=0
PRIORITY=""           # empty => random 1-9, so priority ordering is observable
MAX_RETRIES=2
WATCH=0

ALL_JOBS=(
  sleep-simulator image-resizer pdf-generator csv-processor prime-calculator
  compression-util json-validator matrix-multiplier report-generator log-analyzer
)

usage() {
  # Print the header comment block only — stop at the first line that isn't a comment, so
  # the help text can't drift into code as the script grows.
  awk 'NR > 1 { if (/^#/) { sub(/^# ?/, ""); print } else { exit } }' "$0"
  cat <<EOF

Options:
  -n, --count N          Jobs to submit (default: $COUNT)
  -a, --api URL          Scheduler base URL (default: $API)
  -c, --concurrency N    Parallel in-flight submissions (default: $CONCURRENCY)
  -j, --job NAME         Job image, without the taskq/ prefix (default: random per job)
                         One of: ${ALL_JOBS[*]}
  -s, --strategy NAME    FIRST_AVAILABLE | ROUND_ROBIN | LEAST_LOADED | PRIORITY
  -d, --duration SECS    payload.durationSeconds, clamped 5-20 by the jobs (default: $DURATION)
  -f, --fail-percent N   Percentage submitted with simulateFailure=true (default: $FAIL_PERCENT)
  -p, --priority N       Fixed priority (default: random 1-9)
  -r, --max-retries N    Retry policy maxRetries (default: $MAX_RETRIES)
  -w, --watch            Poll until every submitted job reaches a terminal state, then summarise
  -h, --help             This message
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    -n|--count)         COUNT="$2"; shift 2 ;;
    -a|--api)           API="$2"; shift 2 ;;
    -c|--concurrency)   CONCURRENCY="$2"; shift 2 ;;
    -j|--job)           JOB_IMAGE="$2"; shift 2 ;;
    -s|--strategy)      STRATEGY="$2"; shift 2 ;;
    -d|--duration)      DURATION="$2"; shift 2 ;;
    -f|--fail-percent)  FAIL_PERCENT="$2"; shift 2 ;;
    -p|--priority)      PRIORITY="$2"; shift 2 ;;
    -r|--max-retries)   MAX_RETRIES="$2"; shift 2 ;;
    -w|--watch)         WATCH=1; shift ;;
    -h|--help)          usage; exit 0 ;;
    *) echo "unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

API="${API%/}"

if ! curl -sf --max-time 10 "$API/actuator/health" >/dev/null 2>&1; then
  echo "Cannot reach the scheduler at $API — is it running?" >&2
  exit 1
fi

ONLINE_WORKERS=$(curl -s --max-time 10 "$API/api/v1/workers" | grep -c '"status":"ONLINE"' || echo 0)
echo "Scheduler : $API"
echo "Workers   : $ONLINE_WORKERS online"
echo "Submitting: $COUNT jobs, $CONCURRENCY at a time"
[ "$ONLINE_WORKERS" -eq 0 ] && echo "WARNING: no workers online — jobs will queue until one registers." >&2
echo

RUN_TAG="burst-$(date +%H%M%S)"
TMP_IDS="$(mktemp)"
trap 'rm -f "$TMP_IDS"' EXIT

submit_one() {
  local index="$1"
  local image="${JOB_IMAGE:-${ALL_JOBS[$((RANDOM % ${#ALL_JOBS[@]}))]}}"
  local priority="${PRIORITY:-$((RANDOM % 9 + 1))}"
  local fail="false"
  [ "$FAIL_PERCENT" -gt 0 ] && [ $((RANDOM % 100)) -lt "$FAIL_PERCENT" ] && fail="true"

  # An empty strategy is sent as null so the scheduler applies its configured default.
  local strategy_json="null"
  [ -n "$STRATEGY" ] && strategy_json="\"$STRATEGY\""

  local response
  response=$(curl -s --max-time 30 -X POST "$API/api/v1/jobs" \
    -H "Content-Type: application/json" \
    -d "{
      \"name\": \"$RUN_TAG-$index\",
      \"description\": \"burst submission\",
      \"dockerImage\": \"taskq/$image\",
      \"dockerTag\": \"1.0.0\",
      \"payload\": { \"durationSeconds\": $DURATION, \"simulateFailure\": $fail },
      \"priority\": $priority,
      \"schedulingStrategy\": $strategy_json,
      \"retryPolicy\": {
        \"type\": \"EXPONENTIAL_BACKOFF\",
        \"maxRetries\": $MAX_RETRIES,
        \"initialDelayMs\": 1000,
        \"maxDelayMs\": 8000
      }
    }")

  local job_id
  job_id=$(echo "$response" | grep -o '"jobId":"[^"]*"' | head -1 | sed 's/"jobId":"//;s/"//')
  if [ -n "$job_id" ]; then
    echo "$job_id" >> "$TMP_IDS"
    printf "  %-3s %-18s p%-2s %s\n" "$index" "$image" "$priority" "${fail:+$([ "$fail" = true ] && echo '(will fail)')}"
  else
    echo "  $index FAILED to submit: $(echo "$response" | head -c 160)" >&2
  fi
}

START=$(date +%s)
running=0
for i in $(seq 1 "$COUNT"); do
  submit_one "$i" &
  running=$((running + 1))
  if [ "$running" -ge "$CONCURRENCY" ]; then
    wait -n 2>/dev/null || wait
    running=$((running - 1))
  fi
done
wait

SUBMITTED=$(wc -l < "$TMP_IDS" | tr -d ' ')
echo
echo "Submitted $SUBMITTED/$COUNT jobs in $(( $(date +%s) - START ))s."

if [ "$WATCH" -eq 0 ]; then
  echo "Track them:  curl -s $API/api/v1/dashboard"
  exit 0
fi

echo
echo "Watching until all reach a terminal state (Ctrl-C to stop)..."
DEADLINE=$(( $(date +%s) + 900 ))
while [ "$(date +%s)" -lt "$DEADLINE" ]; do
  snapshot=$(curl -s --max-time 15 "$API/api/v1/jobs?size=200&sort=createdAt,desc")
  line=$(echo "$snapshot" | grep -o "\"name\":\"$RUN_TAG-[0-9]*\",\"status\":\"[A-Z]*\"" | grep -o '"status":"[A-Z]*"' | sed 's/"status":"//;s/"//')
  [ -z "$line" ] && line=$(echo "$snapshot" | grep -o '"status":"[A-Z]*"' | sed 's/"status":"//;s/"//')

  terminal=$(echo "$line" | grep -cE "SUCCEEDED|FAILED|CANCELLED")
  queued=$(echo "$line" | grep -c "QUEUED")
  running_now=$(echo "$line" | grep -cE "RUNNING|ASSIGNED")
  retrying=$(echo "$line" | grep -c "RETRYING")

  # Redraw in place on a terminal; append lines when piped or redirected, where \r would
  # otherwise concatenate every update onto one unreadable line.
  if [ -t 1 ]; then
    printf "\r  terminal=%-4s running=%-4s queued=%-4s retrying=%-4s " \
      "$terminal" "$running_now" "$queued" "$retrying"
  else
    printf "  terminal=%-4s running=%-4s queued=%-4s retrying=%-4s\n" \
      "$terminal" "$running_now" "$queued" "$retrying"
  fi

  [ "$terminal" -ge "$SUBMITTED" ] && break
  sleep 5
done
echo
echo

# Cluster-wide totals: /api/v1/dashboard aggregates every job the scheduler has ever seen,
# not just this burst. The per-worker distribution below IS scoped to this run.
echo "═══════════ CLUSTER TOTALS (all jobs, not just this run) ═══════════"
curl -s --max-time 20 "$API/api/v1/dashboard" | python -c "
import sys, json
try:
    d = json.load(sys.stdin)
except Exception:
    sys.exit('could not parse dashboard response')
t, w = d['totals'], d['workers']
print(f\"  succeeded={t['succeeded']}  failed={t['failed']}  queued={t['queued']}  running={t['running']}\")
print(f\"  success rate  : {d['successRatePct']}%\")
print(f\"  avg execution : {d['avgExecutionTimeMs']}ms\")
print(f\"  avg queue wait: {d['avgQueueWaitMs']}ms\")
print(f\"  workers       : {w['online']} online, utilization {w['utilizationPct']}%\")
print(f\"  total retries : {d['totalRetries']}\")
" 2>/dev/null || echo "  (install python for the summary, or use: curl $API/api/v1/dashboard)"

echo
echo "  This run ($RUN_TAG) — outcome and distribution:"
curl -s --max-time 20 "$API/api/v1/jobs?size=200&sort=createdAt,desc" | python -c "
import sys, json, collections
jobs = [j for j in json.load(sys.stdin)['content'] if j['name'].startswith('$RUN_TAG')]
outcomes = collections.Counter(j['status'] for j in jobs)
print('    ' + '  '.join(f'{status}={n}' for status, n in outcomes.most_common()))
durations = [j['executionDurationMs'] for j in jobs if j['executionDurationMs']]
if durations:
    print(f'    avg duration for this run: {sum(durations)//len(durations)}ms')
counts = collections.Counter((j['assignedWorkerId'] or 'unassigned')[:8] for j in jobs)
for worker, n in counts.most_common():
    print(f'    worker {worker}: {n} job(s)')
" 2>/dev/null
