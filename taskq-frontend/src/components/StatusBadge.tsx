import {
  EXECUTION_STATUS_STYLE,
  JOB_STATUS_STYLE,
  WORKER_STATUS_STYLE,
} from "@/lib/format";
import type { ExecutionStatus, JobStatus, WorkerStatus } from "@/lib/types";

/**
 * Single source of truth for status -> colour mapping across every page. Always renders the
 * glyph AND the label alongside the colour, so state is never communicated by hue alone.
 */
export function StatusBadge({
  status,
  kind = "job",
}: {
  status: JobStatus | WorkerStatus | ExecutionStatus;
  kind?: "job" | "worker" | "execution";
}) {
  const style =
    kind === "worker"
      ? WORKER_STATUS_STYLE[status as WorkerStatus]
      : kind === "execution"
        ? EXECUTION_STATUS_STYLE[status as ExecutionStatus]
        : JOB_STATUS_STYLE[status as JobStatus];

  const color = style?.color ?? "var(--text-muted)";
  const glyph = style?.glyph ?? "•";

  return (
    <span
      className="inline-flex items-center gap-1.5 rounded px-2 py-0.5 text-xs font-medium"
      style={{ color, backgroundColor: "color-mix(in srgb, currentColor 12%, transparent)" }}
    >
      <span aria-hidden="true">{glyph}</span>
      <span>{status}</span>
    </span>
  );
}
