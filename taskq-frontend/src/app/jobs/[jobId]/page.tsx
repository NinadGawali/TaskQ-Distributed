"use client";

import { useState } from "react";
import useSWR from "swr";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, TaskqApiError } from "@/lib/api";
import { formatDuration, formatTimestamp, shortId } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Panel } from "@/components/Panel";
import { StatusBadge } from "@/components/StatusBadge";
import { LogViewer } from "@/components/LogViewer";

const TABS = ["Overview", "Executions", "History", "Logs"] as const;
type Tab = (typeof TABS)[number];

export default function JobDetailPage() {
  const params = useParams<{ jobId: string }>();
  const jobId = params.jobId;
  const [pollInterval] = usePollInterval();
  const [tab, setTab] = useState<Tab>("Overview");
  const [actionError, setActionError] = useState<string | null>(null);

  const job = useSWR(["job", jobId], () => api.job(jobId), { refreshInterval: pollInterval });
  const executions = useSWR(["executions", jobId], () => api.jobExecutions(jobId), {
    refreshInterval: pollInterval,
  });
  const history = useSWR(["history", jobId], () => api.jobHistory(jobId), {
    refreshInterval: pollInterval,
  });
  // Fetched only while the tab is open — log payloads are the heaviest thing this page loads.
  const logs = useSWR(tab === "Logs" ? ["logs", jobId] : null, () => api.jobLogs(jobId), {
    refreshInterval: pollInterval,
  });

  if (job.error) return <ErrorState message={(job.error as Error).message} />;
  if (!job.data) return <EmptyState message="Loading job…" />;

  const data = job.data;
  const cancellable = !["SUCCEEDED", "FAILED", "CANCELLED"].includes(data.status);

  async function onCancel() {
    setActionError(null);
    try {
      await api.cancelJob(jobId);
      await job.mutate();
    } catch (cause) {
      setActionError(cause instanceof TaskqApiError ? cause.message : String(cause));
    }
  }

  return (
    <div className="space-y-4">
      <header className="flex flex-wrap items-center gap-3">
        <Link href="/jobs" className="text-sm hover:underline" style={{ color: "var(--text-muted)" }}>
          ← Jobs
        </Link>
        <h1 className="text-xl font-semibold">{data.name}</h1>
        <StatusBadge status={data.status} />
        {cancellable && (
          <button
            onClick={onCancel}
            className="ml-auto rounded border px-3 py-1 text-sm hairline"
            style={{ color: "var(--status-critical)" }}
          >
            Cancel Job
          </button>
        )}
      </header>

      {actionError && <ErrorState message={actionError} />}

      <div className="flex gap-1 border-b hairline">
        {TABS.map((name) => (
          <button
            key={name}
            onClick={() => setTab(name)}
            className="px-3 py-2 text-sm"
            style={{
              color: tab === name ? "var(--text-primary)" : "var(--text-muted)",
              borderBottom: tab === name ? "2px solid var(--series-1)" : "2px solid transparent",
            }}
          >
            {name}
          </button>
        ))}
      </div>

      {tab === "Overview" && (
        <Panel>
          <dl className="grid gap-x-8 gap-y-3 text-sm sm:grid-cols-2">
            <Detail label="Job ID" value={data.jobId} mono />
            <Detail label="Correlation ID" value={data.correlationId} mono />
            <Detail label="Image" value={`${data.dockerImage}:${data.dockerTag}`} mono />
            <Detail label="Priority" value={String(data.priority)} />
            <Detail label="Strategy" value={data.schedulingStrategy ?? "server default"} />
            <Detail
              label="Assigned Worker"
              value={data.assignedWorkerId ? shortId(data.assignedWorkerId, 12) : "—"}
              mono
            />
            <Detail label="Created" value={formatTimestamp(data.createdAt)} />
            <Detail label="Started" value={formatTimestamp(data.startedAt)} />
            <Detail label="Completed" value={formatTimestamp(data.completedAt)} />
            <Detail label="Duration" value={formatDuration(data.executionDurationMs)} />
            <Detail label="Exit Code" value={data.lastExitCode?.toString() ?? "—"} />
            <Detail label="Description" value={data.description ?? "—"} />
          </dl>
          {data.payload && (
            <div className="mt-4">
              <div className="mb-1 text-xs" style={{ color: "var(--text-secondary)" }}>
                Payload
              </div>
              <pre
                className="overflow-x-auto rounded p-3 font-mono text-xs"
                style={{ backgroundColor: "var(--surface-2)" }}
              >
                {JSON.stringify(data.payload, null, 2)}
              </pre>
            </div>
          )}
        </Panel>
      )}

      {tab === "Executions" && (
        <Panel>
          {!executions.data ? (
            <EmptyState message="Loading executions…" />
          ) : executions.data.length === 0 ? (
            <EmptyState message="No execution attempts yet." />
          ) : (
            <div className="space-y-3">
              {executions.data.map((execution) => (
                <div
                  key={execution.id}
                  className="rounded border p-3 hairline"
                  style={{ backgroundColor: "var(--surface-2)" }}
                >
                  <div className="flex flex-wrap items-center gap-3 text-sm">
                    <span className="font-medium">Attempt {execution.attemptNumber}</span>
                    <StatusBadge status={execution.status} kind="execution" />
                    <span className="tabular text-xs" style={{ color: "var(--text-muted)" }}>
                      exit {execution.exitCode ?? "—"} · {formatDuration(execution.durationMs)}
                    </span>
                    <span
                      className="ml-auto font-mono text-xs"
                      style={{ color: "var(--text-muted)" }}
                    >
                      worker {shortId(execution.workerId)} · container{" "}
                      {shortId(execution.containerId, 12)}
                    </span>
                  </div>
                  {execution.failureReason && (
                    <p className="mt-2 text-xs" style={{ color: "var(--status-critical)" }}>
                      {execution.failureReason}
                    </p>
                  )}
                </div>
              ))}
            </div>
          )}
        </Panel>
      )}

      {tab === "Logs" && (
        <Panel title={logs.data ? `${logs.data.length} log chunk(s) captured` : "Container output"}>
          {logs.error ? (
            <ErrorState message={(logs.error as Error).message} />
          ) : !logs.data ? (
            <EmptyState message="Loading logs…" />
          ) : (
            <LogViewer entries={logs.data} />
          )}
        </Panel>
      )}

      {tab === "History" && (
        <Panel>
          {!history.data ? (
            <EmptyState message="Loading history…" />
          ) : history.data.length === 0 ? (
            <EmptyState message="No transitions recorded." />
          ) : (
            <ol className="space-y-2">
              {history.data.map((entry) => (
                <li key={entry.id} className="flex flex-wrap items-center gap-3 text-sm">
                  <span
                    className="tabular w-44 shrink-0 text-xs"
                    style={{ color: "var(--text-muted)" }}
                  >
                    {formatTimestamp(entry.occurredAt)}
                  </span>
                  {entry.previousStatus && (
                    <>
                      <StatusBadge status={entry.previousStatus} />
                      <span aria-hidden="true" style={{ color: "var(--text-muted)" }}>
                        →
                      </span>
                    </>
                  )}
                  <StatusBadge status={entry.newStatus} />
                  <span className="text-xs" style={{ color: "var(--text-secondary)" }}>
                    {entry.reason}
                  </span>
                </li>
              ))}
            </ol>
          )}
        </Panel>
      )}
    </div>
  );
}

function Detail({ label, value, mono }: { label: string; value: string; mono?: boolean }) {
  return (
    <div>
      <dt className="text-xs" style={{ color: "var(--text-muted)" }}>
        {label}
      </dt>
      <dd className={mono ? "font-mono text-xs" : ""} style={{ color: "var(--text-primary)" }}>
        {value}
      </dd>
    </div>
  );
}
