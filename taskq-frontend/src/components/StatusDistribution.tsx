import { JOB_STATUS_STYLE } from "@/lib/format";
import type { JobStatus } from "@/lib/types";

/**
 * Segmented bar of jobs by status, with a legend that direct-labels every segment's count.
 * The counts and names are the primary channel — the status hues (which include a red/green
 * pair that is not colourblind-separable) only reinforce them.
 */
export function StatusDistribution({ totals }: { totals: Record<string, number> }) {
  const segments: { status: JobStatus; count: number }[] = (
    ["RUNNING", "QUEUED", "ASSIGNED", "RETRYING", "SUCCEEDED", "FAILED", "CANCELLED"] as JobStatus[]
  )
    .map((status) => ({ status, count: totals[status.toLowerCase()] ?? 0 }))
    .filter((segment) => segment.count > 0);

  const total = segments.reduce((sum, segment) => sum + segment.count, 0);

  if (total === 0) {
    return (
      <div className="py-6 text-center text-sm" style={{ color: "var(--text-muted)" }}>
        No jobs submitted yet.
      </div>
    );
  }

  return (
    <div>
      <div className="flex h-3 w-full gap-[2px] overflow-hidden rounded">
        {segments.map((segment) => (
          <div
            key={segment.status}
            title={`${segment.status}: ${segment.count}`}
            style={{
              width: `${(segment.count / total) * 100}%`,
              backgroundColor: JOB_STATUS_STYLE[segment.status].color,
            }}
          />
        ))}
      </div>
      <ul className="mt-3 grid grid-cols-2 gap-x-6 gap-y-1 sm:grid-cols-3">
        {segments.map((segment) => (
          <li key={segment.status} className="flex items-center gap-2 text-xs">
            <span
              aria-hidden="true"
              className="inline-block h-2.5 w-2.5 shrink-0 rounded-sm"
              style={{ backgroundColor: JOB_STATUS_STYLE[segment.status].color }}
            />
            <span className="flex-1" style={{ color: "var(--text-secondary)" }}>
              {segment.status}
            </span>
            <span className="tabular font-medium" style={{ color: "var(--text-primary)" }}>
              {segment.count}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
