import type {
  ApiError,
  Dashboard,
  Job,
  JobExecution,
  JobHistoryEntry,
  JobSummary,
  LogEntry,
  Page,
  Worker,
} from "./types";

/**
 * Single typed client for the Scheduler API — one place where request shapes, error handling
 * and the base URL live, so no page hand-rolls a fetch. See docs/10-frontend-design.md.
 */
export const API_BASE =
  process.env.NEXT_PUBLIC_TASKQ_API_BASE?.replace(/\/$/, "") ?? "http://localhost:8080";

export class TaskqApiError extends Error {
  readonly status: number;
  readonly correlationId: string | null;

  constructor(message: string, status: number, correlationId: string | null) {
    super(message);
    this.name = "TaskqApiError";
    this.status = status;
    this.correlationId = correlationId;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE}${path}`, {
      ...init,
      headers: { "Content-Type": "application/json", ...(init?.headers ?? {}) },
      cache: "no-store",
    });
  } catch (cause) {
    // Distinguish "scheduler unreachable" from "scheduler said no" — the former is by far the
    // most common state while developing and deserves an actionable message.
    throw new TaskqApiError(
      `Cannot reach the Scheduler API at ${API_BASE}. Is it running?`,
      0,
      null,
    );
  }

  if (!response.ok) {
    let message = `${response.status} ${response.statusText}`;
    let correlationId: string | null = response.headers.get("X-Correlation-Id");
    try {
      const body = (await response.json()) as ApiError;
      if (body?.message) message = body.message;
      if (body?.correlationId) correlationId = body.correlationId;
    } catch {
      // Non-JSON error body — keep the status-line message.
    }
    throw new TaskqApiError(message, response.status, correlationId);
  }

  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

export interface JobSubmitPayload {
  name: string;
  description?: string;
  dockerImage: string;
  dockerTag: string;
  payload: Record<string, unknown>;
  priority: number;
  schedulingStrategy: string | null;
  retryPolicy: {
    type: string;
    maxRetries: number;
    initialDelayMs: number;
    maxDelayMs: number;
  };
}

export const api = {
  dashboard: () => request<Dashboard>("/api/v1/dashboard"),

  jobs: (
    params: { page?: number; size?: number; status?: string; search?: string; sort?: string } = {},
  ) => {
    const query = new URLSearchParams();
    query.set("page", String(params.page ?? 0));
    query.set("size", String(params.size ?? 20));
    query.set("sort", params.sort ?? "createdAt,desc");
    if (params.status) query.set("status", params.status);
    // Server-side: a search must find matches on every page, not just the loaded one.
    if (params.search?.trim()) query.set("search", params.search.trim());
    return request<Page<JobSummary>>(`/api/v1/jobs?${query.toString()}`);
  },

  jobLogs: (jobId: string, executionId?: string) => {
    const query = executionId ? `?executionId=${encodeURIComponent(executionId)}` : "";
    return request<LogEntry[]>(`/api/v1/jobs/${jobId}/logs${query}`);
  },

  logs: (
    params: {
      jobId?: string;
      correlationId?: string;
      executionId?: string;
      workerId?: string;
      logLevel?: string;
      page?: number;
      size?: number;
    } = {},
  ) => {
    const query = new URLSearchParams();
    query.set("page", String(params.page ?? 0));
    query.set("size", String(params.size ?? 50));
    for (const key of ["jobId", "correlationId", "executionId", "workerId", "logLevel"] as const) {
      const value = params[key];
      if (value && String(value).trim()) query.set(key, String(value).trim());
    }
    return request<Page<LogEntry>>(`/api/v1/logs?${query.toString()}`);
  },

  job: (jobId: string) => request<Job>(`/api/v1/jobs/${jobId}`),
  jobExecutions: (jobId: string) => request<JobExecution[]>(`/api/v1/jobs/${jobId}/executions`),
  jobHistory: (jobId: string) => request<JobHistoryEntry[]>(`/api/v1/jobs/${jobId}/history`),

  submitJob: (payload: JobSubmitPayload) =>
    request<{ jobId: string; status: string; correlationId: string; createdAt: string }>(
      "/api/v1/jobs",
      { method: "POST", body: JSON.stringify(payload) },
    ),

  cancelJob: (jobId: string) => request<Job>(`/api/v1/jobs/${jobId}/cancel`, { method: "POST" }),

  workers: (params: { page?: number; size?: number } = {}) => {
    const query = new URLSearchParams();
    query.set("page", String(params.page ?? 0));
    query.set("size", String(params.size ?? 50));
    return request<Page<Worker>>(`/api/v1/workers?${query.toString()}`);
  },

  worker: (workerId: string) => request<Worker>(`/api/v1/workers/${workerId}`),
};

/** SWR fetcher keyed by a tuple of [resource, ...args]. */
export const swrFetcher = <T,>(fn: () => Promise<T>) => fn;
