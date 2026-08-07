"use client";

import useSWR from "swr";
import Link from "next/link";
import { api } from "@/lib/api";
import { formatDuration, formatTimestamp } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Panel } from "@/components/Panel";
import { StatusBadge } from "@/components/StatusBadge";

/** Terminal-state-only view — the audit/reporting counterpart to the live Jobs list. */
export default function HistoryPage() {
  const [pollInterval] = usePollInterval();
  const { data, error } = useSWR("history-jobs", () => api.jobs({ size: 100 }), {
    refreshInterval: pollInterval,
  });

  const terminal = (data?.content ?? []).filter((job) =>
    ["SUCCEEDED", "FAILED", "CANCELLED"].includes(job.status),
  );

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-semibold">Execution History</h1>
      <Panel>
        {error ? (
          <ErrorState message={(error as Error).message} />
        ) : !data ? (
          <EmptyState message="Loading history…" />
        ) : terminal.length === 0 ? (
          <EmptyState message="No completed jobs yet." />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead>
                <tr style={{ color: "var(--text-muted)" }} className="text-xs uppercase">
                  <th className="pb-2 pr-4 font-medium">Job</th>
                  <th className="pb-2 pr-4 font-medium">Outcome</th>
                  <th className="pb-2 pr-4 font-medium">Duration</th>
                  <th className="pb-2 font-medium">Submitted</th>
                </tr>
              </thead>
              <tbody className="divide-y" style={{ borderColor: "var(--border-hairline)" }}>
                {terminal.map((job) => (
                  <tr key={job.jobId}>
                    <td className="py-2 pr-4">
                      <Link href={`/jobs/${job.jobId}`} className="hover:underline">
                        {job.name}
                      </Link>
                    </td>
                    <td className="py-2 pr-4">
                      <StatusBadge status={job.status} />
                    </td>
                    <td className="tabular py-2 pr-4">{formatDuration(job.executionDurationMs)}</td>
                    <td className="py-2 text-xs" style={{ color: "var(--text-muted)" }}>
                      {formatTimestamp(job.createdAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
    </div>
  );
}
