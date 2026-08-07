"use client";

import { useState } from "react";
import useSWR from "swr";
import Link from "next/link";
import { api } from "@/lib/api";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Panel } from "@/components/Panel";
import { LogViewer } from "@/components/LogViewer";

const LEVELS = ["", "INFO", "WARN", "ERROR"];

/**
 * Cross-cutting log search — the "find everything for correlation X" view from
 * docs/00-overview.md. All filtering is server-side.
 */
export default function LogsPage() {
  const [pollInterval] = usePollInterval();
  const [filters, setFilters] = useState({
    correlationId: "",
    executionId: "",
    workerId: "",
    logLevel: "",
  });
  const [applied, setApplied] = useState(filters);
  const [page, setPage] = useState(0);

  const { data, error, isLoading } = useSWR(
    ["logs", applied, page],
    () => api.logs({ ...applied, page, size: 50 }),
    { refreshInterval: pollInterval },
  );

  const update = (key: keyof typeof filters, value: string) =>
    setFilters((previous) => ({ ...previous, [key]: value }));

  function onSearch(event: React.FormEvent) {
    event.preventDefault();
    setPage(0);
    setApplied(filters);
  }

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-semibold">Logs</h1>

      <Panel title="Filters">
        <form onSubmit={onSearch} className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <Field label="Correlation ID">
            <Input value={filters.correlationId} onChange={(v) => update("correlationId", v)} placeholder="c-…" />
          </Field>
          <Field label="Execution ID">
            <Input value={filters.executionId} onChange={(v) => update("executionId", v)} placeholder="uuid" />
          </Field>
          <Field label="Worker ID">
            <Input value={filters.workerId} onChange={(v) => update("workerId", v)} placeholder="uuid" />
          </Field>
          <Field label="Level">
            <select
              value={filters.logLevel}
              onChange={(event) => update("logLevel", event.target.value)}
              className="w-full rounded border px-3 py-1.5 text-sm outline-none hairline"
              style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
            >
              {LEVELS.map((level) => (
                <option key={level || "all"} value={level}>
                  {level || "All levels"}
                </option>
              ))}
            </select>
          </Field>
          <div className="flex items-end gap-2 sm:col-span-2 lg:col-span-4">
            <button
              type="submit"
              className="rounded px-4 py-1.5 text-sm font-medium"
              style={{ backgroundColor: "var(--series-1)", color: "#fff" }}
            >
              Search
            </button>
            <button
              type="button"
              onClick={() => {
                const cleared = { correlationId: "", executionId: "", workerId: "", logLevel: "" };
                setFilters(cleared);
                setApplied(cleared);
                setPage(0);
              }}
              className="rounded border px-4 py-1.5 text-sm hairline"
              style={{ color: "var(--text-secondary)" }}
            >
              Clear
            </button>
          </div>
        </form>
      </Panel>

      <Panel
        title={data ? `${data.totalElements} log entr${data.totalElements === 1 ? "y" : "ies"}` : "Results"}
      >
        {error ? (
          <ErrorState message={(error as Error).message} />
        ) : isLoading || !data ? (
          <EmptyState message="Loading logs…" />
        ) : data.content.length === 0 ? (
          <EmptyState message="No logs match these filters. Jobs must have run and reported output." />
        ) : (
          <>
            <div className="mb-3 flex flex-wrap gap-2 text-xs">
              {Array.from(new Set(data.content.map((entry) => entry.jobId))).slice(0, 8).map((jobId) => {
                const entry = data.content.find((candidate) => candidate.jobId === jobId)!;
                return (
                  <Link
                    key={jobId}
                    href={`/jobs/${jobId}`}
                    className="rounded px-2 py-0.5 hover:underline"
                    style={{ backgroundColor: "var(--surface-2)", color: "var(--series-1)" }}
                  >
                    {entry.jobName}
                  </Link>
                );
              })}
            </div>
            <LogViewer entries={data.content} showJobColumn />
            {data.totalPages > 1 && (
              <div className="mt-3 flex items-center justify-between text-sm">
                <span style={{ color: "var(--text-muted)" }}>
                  Page {data.number + 1} of {data.totalPages}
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
          </>
        )}
      </Panel>
    </div>
  );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <label className="block">
      <span className="mb-1 block text-xs" style={{ color: "var(--text-secondary)" }}>
        {label}
      </span>
      {children}
    </label>
  );
}

function Input({
  value,
  onChange,
  placeholder,
}: {
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
}) {
  return (
    <input
      value={value}
      onChange={(event) => onChange(event.target.value)}
      placeholder={placeholder}
      className="w-full rounded border px-3 py-1.5 font-mono text-xs outline-none hairline"
      style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
    />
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
