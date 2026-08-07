import type { JobStatus, WorkerStatus, ExecutionStatus } from "./types";

export function formatDuration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return "—";
  if (ms < 1000) return `${ms}ms`;
  const seconds = ms / 1000;
  if (seconds < 60) return `${seconds.toFixed(1)}s`;
  const minutes = Math.floor(seconds / 60);
  return `${minutes}m ${Math.round(seconds % 60)}s`;
}

export function timeAgo(iso: string | null | undefined): string {
  if (!iso) return "—";
  const then = new Date(iso).getTime();
  if (Number.isNaN(then)) return "—";
  const deltaSeconds = Math.max(0, Math.floor((Date.now() - then) / 1000));
  if (deltaSeconds < 5) return "just now";
  if (deltaSeconds < 60) return `${deltaSeconds}s ago`;
  if (deltaSeconds < 3600) return `${Math.floor(deltaSeconds / 60)}m ago`;
  if (deltaSeconds < 86400) return `${Math.floor(deltaSeconds / 3600)}h ago`;
  return `${Math.floor(deltaSeconds / 86400)}d ago`;
}

export function formatTimestamp(iso: string | null | undefined): string {
  if (!iso) return "—";
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? "—" : date.toLocaleString();
}

/**
 * Status colour + the glyph that accompanies it. Every consumer renders the label text too —
 * the status palette's red/green pair is not colourblind-separable, so colour is never the
 * only channel carrying state (see docs/10-frontend-design.md).
 */
export const JOB_STATUS_STYLE: Record<JobStatus, { color: string; glyph: string }> = {
  QUEUED: { color: "var(--text-muted)", glyph: "•" },
  ASSIGNED: { color: "var(--series-1)", glyph: "→" },
  RUNNING: { color: "var(--series-1)", glyph: "▶" },
  RETRYING: { color: "var(--status-warning)", glyph: "↻" },
  SUCCEEDED: { color: "var(--status-good)", glyph: "✓" },
  FAILED: { color: "var(--status-critical)", glyph: "✕" },
  CANCELLED: { color: "var(--text-muted)", glyph: "⊘" },
};

export const EXECUTION_STATUS_STYLE: Record<ExecutionStatus, { color: string; glyph: string }> = {
  DISPATCHED: { color: "var(--series-1)", glyph: "→" },
  DISPATCH_FAILED: { color: "var(--status-serious)", glyph: "!" },
  RUNNING: { color: "var(--series-1)", glyph: "▶" },
  SUCCEEDED: { color: "var(--status-good)", glyph: "✓" },
  FAILED: { color: "var(--status-critical)", glyph: "✕" },
  ORPHANED: { color: "var(--status-serious)", glyph: "?" },
  CANCELLED: { color: "var(--text-muted)", glyph: "⊘" },
};

export const WORKER_STATUS_STYLE: Record<WorkerStatus, { color: string; glyph: string }> = {
  ONLINE: { color: "var(--status-good)", glyph: "●" },
  OFFLINE: { color: "var(--status-critical)", glyph: "○" },
};

export function shortId(id: string | null | undefined, length = 8): string {
  if (!id) return "—";
  return id.slice(0, length);
}
