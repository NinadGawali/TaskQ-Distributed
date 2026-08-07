"use client";

import { useEffect, useState } from "react";
import useSWR from "swr";
import Link from "next/link";
import { api } from "@/lib/api";
import { formatDuration, shortId, timeAgo } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Panel } from "@/components/Panel";
import { StatusBadge } from "@/components/StatusBadge";
import type { JobStatus } from "@/lib/types";

const STATUSES: (JobStatus | "")[] = [
  "",
  "QUEUED",
  "ASSIGNED",
  "RUNNING",
  "RETRYING",
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
];

export default function JobsPage() {
  const [pollInterval] = usePollInterval();
  const [status, setStatus] = useState<string>("");
  const [page, setPage] = useState(0);
  const [search, setSearch] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");

  // Debounced so typing doesn't fire a query per keystroke; the filtering itself happens in
  // the database, so a match on any page is found (docs/04-api-contracts.md).
  useEffect(() => {
    const timer = setTimeout(() => {
      setDebouncedSearch(search);
      setPage(0);
    }, 300);
    return () => clearTimeout(timer);
  }, [search]);

  const { data, error, isLoading } = useSWR(
    ["jobs", status, debouncedSearch, page],
    () => api.jobs({ page, size: 20, status: status || undefined, search: debouncedSearch }),
    { refreshInterval: pollInterval },
  );

  const rows = data?.content ?? [];

  return (
    <div className="space-y-4">
      <header className="flex items-center justify-between">
        <h1 className="text-xl font-semibold">Jobs</h1>
        <Link
          href="/jobs/submit"
          className="rounded px-3 py-1.5 text-sm font-medium"
          style={{ backgroundColor: "var(--series-1)", color: "#fff" }}
        >
          Submit Job
        </Link>
      </header>

      <div className="flex flex-wrap gap-2">
        <input
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          placeholder="Search name, description or image…"
          className="w-72 rounded border px-3 py-1.5 text-sm outline-none hairline"
          style={{ backgroundColor: "var(--surface-1)", color: "var(--text-primary)" }}
        />
        <select
          value={status}
          onChange={(event) => {
            setStatus(event.target.value);
            setPage(0);
          }}
          className="rounded border px-3 py-1.5 text-sm outline-none hairline"
          style={{ backgroundColor: "var(--surface-1)", color: "var(--text-primary)" }}
        >
          {STATUSES.map((value) => (
            <option key={value || "all"} value={value}>
              {value || "All statuses"}
            </option>
          ))}
        </select>
      </div>

      <Panel>
        {error ? (
          <ErrorState message={(error as Error).message} />
        ) : isLoading ? (
          <EmptyState message="Loading jobs…" />
        ) : rows.length === 0 ? (
          <EmptyState message={debouncedSearch ? `No jobs match "${debouncedSearch}".` : "No jobs match this filter."} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead>
                <tr style={{ color: "var(--text-muted)" }} className="text-xs uppercase">
                  <th className="pb-2 pr-4 font-medium">Name</th>
                  <th className="pb-2 pr-4 font-medium">Status</th>
                  <th className="pb-2 pr-4 font-medium">Priority</th>
                  <th className="pb-2 pr-4 font-medium">Worker</th>
                  <th className="pb-2 pr-4 font-medium">Duration</th>
                  <th className="pb-2 font-medium">Created</th>
                </tr>
              </thead>
              <tbody className="divide-y" style={{ borderColor: "var(--border-hairline)" }}>
                {rows.map((job) => (
                  <tr key={job.jobId}>
                    <td className="py-2 pr-4">
                      <Link href={`/jobs/${job.jobId}`} className="hover:underline">
                        {job.name}
                      </Link>
                    </td>
                    <td className="py-2 pr-4">
                      <StatusBadge status={job.status} />
                    </td>
                    <td className="tabular py-2 pr-4">{job.priority}</td>
                    <td className="tabular py-2 pr-4" style={{ color: "var(--text-secondary)" }}>
                      {job.assignedWorkerId ? (
                        <Link href={`/workers/${job.assignedWorkerId}`} className="hover:underline">
                          {shortId(job.assignedWorkerId)}
                        </Link>
                      ) : (
                        "—"
                      )}
                    </td>
                    <td className="tabular py-2 pr-4">{formatDuration(job.executionDurationMs)}</td>
                    <td className="py-2 text-xs" style={{ color: "var(--text-muted)" }}>
                      {timeAgo(job.createdAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-between text-sm">
          <span style={{ color: "var(--text-muted)" }}>
            Page {data.number + 1} of {data.totalPages} · {data.totalElements} jobs
          </span>
          <div className="flex gap-2">
            <PagerButton disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
              Previous
            </PagerButton>
            <PagerButton
              disabled={page >= data.totalPages - 1}
              onClick={() => setPage((p) => p + 1)}
            >
              Next
            </PagerButton>
          </div>
        </div>
      )}
    </div>
  );
}

function PagerButton({
  children,
  disabled,
  onClick,
}: {
  children: React.ReactNode;
  disabled: boolean;
  onClick: () => void;
}) {
  return (
    <button
      onClick={onClick}
      disabled={disabled}
      className="rounded border px-3 py-1 text-sm disabled:opacity-40 hairline"
      style={{ backgroundColor: "var(--surface-1)", color: "var(--text-primary)" }}
    >
      {children}
    </button>
  );
}
