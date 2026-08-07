# Scheduling Algorithms (Strategy Pattern)

## Interface Contract

```java
public interface SchedulingStrategy {
    /**
     * Pure function: given a job and the current eligible-worker snapshot,
     * return the worker that should execute it, or empty if none qualify.
     * MUST NOT perform I/O (no DB, no HTTP) — testable with plain in-memory data.
     */
    Optional<WorkerSnapshot> selectWorker(Job job, List<WorkerSnapshot> eligibleWorkers);

    SchedulingStrategyType type();
}
```

`eligibleWorkers` is pre-filtered by `WorkerRegistry` to `status == ONLINE && currentLoad < maxConcurrency` — strategies never need to filter liveness/capacity themselves, only *rank/select among* already-eligible candidates. This keeps each strategy implementation small (10-30 lines) and focused purely on its selection heuristic.

## Strategy Resolution (Factory Pattern)

```java
@Component
public class SchedulingStrategyFactory {
    private final Map<SchedulingStrategyType, SchedulingStrategy> strategies; // injected by Spring, keyed by type()

    public SchedulingStrategy resolve(Job job) {
        SchedulingStrategyType requested = job.getSchedulingStrategy();
        return strategies.getOrDefault(requested, strategies.get(defaultStrategy));
    }
}
```

Spring collects all `SchedulingStrategy` beans into a list; the factory indexes them by `type()` at construction. Adding a 5th algorithm later means writing one new `@Component` class — zero changes to `SchedulerEngine` or the factory.

The strategy can be selected **per job** (submitted in the job payload, e.g. a latency-sensitive job requests `LEAST_LOADED`) or globally via `taskq.scheduler.default-strategy` config property, with per-job overriding global.

## First Available

Pick the first eligible worker in registry iteration order (registration order). Simplest possible policy — O(1) after registry filter.

```
selectWorker(job, workers):
    return workers.isEmpty() ? empty : workers.get(0)
```

**Use case**: lowest scheduling overhead; acceptable when workers are near-homogeneous and job volume is low. This is the degenerate baseline strategy other algorithms are compared against.

## Round Robin

Cycles through eligible workers in order, tracking the last-assigned index (per-strategy-instance atomic counter, not per-job).

```
state: AtomicInteger cursor = 0

selectWorker(job, workers):
    if workers.isEmpty(): return empty
    index = cursor.getAndIncrement() % workers.size()
    return workers.get(index)
```

**Care point**: `workers` composition changes tick-to-tick as workers go on/offline, so "round robin" is *approximate* fairness (a cursor value valid for a 3-worker list may point somewhere different once a worker drops to 2) — this is accepted as a V1 tradeoff; true fairness would require per-worker assignment counters, which is what `LeastLoaded` effectively provides instead.

**Use case**: even distribution of job *count* across homogeneous workers, independent of per-job resource cost.

## Least Loaded

Selects the worker with the lowest `currentLoad / maxConcurrency` ratio (normalized load), so heterogeneous-capacity workers are compared fairly rather than by raw running-container count.

```
selectWorker(job, workers):
    if workers.isEmpty(): return empty
    return workers.min_by(w -> w.currentLoad / w.maxConcurrency)
```

**Use case**: default/recommended strategy for production — actively balances based on real-time load reported via heartbeats, so a worker running fewer but heavier jobs isn't unfairly favored over one running many light jobs (raw count comparison would get this wrong).

## Priority Scheduling

Not a worker-selection heuristic — a **queue-ordering** heuristic layered on top of one of the above. Jobs are dequeued in priority order (higher `priority` value first, ties broken by `created_at` ascending — FIFO within a priority tier), then worker selection for that dequeued job delegates to the configured secondary strategy (default: Least Loaded).

```
// Handled by JobQueue ordering (priority-aware queue, see 07-queue-design.md),
// NOT inside SchedulingStrategy.selectWorker — priority affects WHICH job is
// scheduled next, LeastLoaded/RoundRobin/FirstAvailable affect WHICH worker gets it.
selectWorker(job, workers):
    return leastLoadedStrategy.selectWorker(job, workers)
```

This is a deliberate design choice: "priority" answers *when in the queue order* a job is considered, while First Available/Round Robin/Least Loaded answer *which worker* — conflating them into one strategy would make Priority impossible to combine with the others. `PriorityStrategy` exists as a distinct `SchedulingStrategyType` for API/config clarity, but internally composes `LeastLoadedStrategy` for the worker-selection half.

## Comparison Summary

| Strategy | Selection basis | Complexity | Best for |
|---|---|---|---|
| First Available | Registration order | O(1) | Lowest overhead, homogeneous low-volume workloads |
| Round Robin | Rotating cursor | O(1) | Even job-count distribution, homogeneous workers |
| Least Loaded | Normalized current load | O(n) eligible workers | Heterogeneous capacity, production default |
| Priority | Queue order (+ delegates worker pick) | O(log n) dequeue (priority queue) | Mixed-urgency workloads (e.g. interactive vs. batch jobs) |

## Extensibility

A future strategy (e.g., **Bin Packing** to maximize container density per worker, or **Affinity** to pin certain job types to workers with GPUs) is added by implementing `SchedulingStrategy`, annotating `@Component`, and registering a new `SchedulingStrategyType` enum value — no change to `SchedulerEngine`, `SchedulingStrategyFactory`, or existing strategies (Open/Closed Principle).
