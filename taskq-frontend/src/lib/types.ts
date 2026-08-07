/**
 * Mirrors the DTOs in taskq-common. Kept hand-written (rather than generated) so the shapes
 * the UI depends on are explicit and reviewable; see docs/04-api-contracts.md for the source
 * of truth.
 */

export type JobStatus =
  | "QUEUED"
  | "ASSIGNED"
  | "RUNNING"
  | "RETRYING"
  | "SUCCEEDED"
  | "FAILED"
  | "CANCELLED";

export type ExecutionStatus =
  | "DISPATCHED"
  | "DISPATCH_FAILED"
  | "RUNNING"
  | "SUCCEEDED"
  | "FAILED"
  | "ORPHANED"
  | "CANCELLED";

export type WorkerStatus = "ONLINE" | "OFFLINE";

export type SchedulingStrategyType =
  | "FIRST_AVAILABLE"
  | "ROUND_ROBIN"
  | "LEAST_LOADED"
  | "PRIORITY";

export type RetryPolicyType = "NONE" | "FIXED_DELAY" | "EXPONENTIAL_BACKOFF";

export interface Job {
  jobId: string;
  name: string;
  description: string | null;
  dockerImage: string;
  dockerTag: string;
  payload: Record<string, unknown> | null;
  priority: number;
  schedulingStrategy: SchedulingStrategyType | null;
  status: JobStatus;
  assignedWorkerId: string | null;
  correlationId: string;
  createdAt: string;
  startedAt: string | null;
  completedAt: string | null;
  lastExitCode: number | null;
  executionDurationMs: number | null;
}

export interface JobSummary {
  jobId: string;
  name: string;
  status: JobStatus;
  priority: number;
  assignedWorkerId: string | null;
  createdAt: string;
  executionDurationMs: number | null;
}

export interface JobExecution {
  id: string;
  jobId: string;
  workerId: string | null;
  attemptNumber: number;
  executionId: string;
  status: ExecutionStatus;
  containerId: string | null;
  exitCode: number | null;
  dispatchedAt: string;
  startedAt: string | null;
  completedAt: string | null;
  durationMs: number | null;
  failureReason: string | null;
}

export interface JobHistoryEntry {
  id: number;
  previousStatus: JobStatus | null;
  newStatus: JobStatus;
  reason: string | null;
  occurredAt: string;
}

export interface Worker {
  workerId: string;
  name: string;
  host: string;
  port: number;
  status: WorkerStatus;
  maxConcurrency: number;
  currentLoad: number;
  registeredAt: string;
  lastHeartbeatAt: string | null;
  version: string | null;
}

export interface Dashboard {
  totals: {
    queued: number;
    assigned: number;
    running: number;
    retrying: number;
    succeeded: number;
    failed: number;
    cancelled: number;
    total: number;
  };
  queueSize: number;
  workers: {
    online: number;
    offline: number;
    runningContainers: number;
    utilizationPct: number;
    resourceAverages: Record<string, number>;
  };
  successRatePct: number;
  failureRatePct: number;
  avgExecutionTimeMs: number | null;
  avgQueueWaitMs: number | null;
  activeStrategy: SchedulingStrategyType | null;
  totalRetries: number;
  recentActivity: {
    jobId: string;
    jobName: string;
    type: string;
    reason: string | null;
    at: string;
  }[];
}

export interface Page<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface ApiError {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  correlationId: string | null;
  path: string;
}

export interface LogEntry {
  id: number;
  jobId: string;
  jobName: string;
  executionId: string;
  attemptNumber: number;
  workerId: string | null;
  containerId: string | null;
  correlationId: string;
  logLevel: string;
  content: string;
  loggedAt: string;
}
