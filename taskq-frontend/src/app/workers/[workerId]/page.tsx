"use client";

import useSWR from "swr";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api } from "@/lib/api";
import { formatTimestamp, timeAgo } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Meter, Panel, StatTile } from "@/components/Panel";
import { StatusBadge } from "@/components/StatusBadge";

export default function WorkerDetailPage() {
  const params = useParams<{ workerId: string }>();
  const workerId = params.workerId;
  const [pollInterval] = usePollInterval();

  const { data, error } = useSWR(["worker", workerId], () => api.worker(workerId), {
    refreshInterval: pollInterval,
  });
  const jobs = useSWR(["jobs-all", workerId], () => api.jobs({ size: 100 }), {
    refreshInterval: pollInterval,
  });

  if (error) return <ErrorState message={(error as Error).message} />;
  if (!data) return <EmptyState message="Loading worker…" />;

  const utilization =
    data.maxConcurrency === 0 ? 0 : (data.currentLoad / data.maxConcurrency) * 100;

  const workerJobs = (jobs.data?.content ?? []).filter((job) => job.assignedWorkerId === workerId);

  return (
    <div className="space-y-4">
      <header className="flex flex-wrap items-center gap-3">
        <Link
          href="/workers"
          className="text-sm hover:underline"
          style={{ color: "var(--text-muted)" }}
        >
          ← Workers
        </Link>
        <h1 className="text-xl font-semibold">{data.name}</h1>
        <StatusBadge status={data.status} kind="worker" />
      </header>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <StatTile label="Current Load" value={`${data.currentLoad}/${data.maxConcurrency}`} />
        <StatTile label="Utilization" value={`${utilization.toFixed(0)}%`} />
        <StatTile label="Last Heartbeat" value={timeAgo(data.lastHeartbeatAt)} />
        <StatTile label="Version" value={data.version ?? "—"} />
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Panel title="Details">
          <dl className="space-y-2 text-sm">
            <Row label="Worker ID" value={data.workerId} mono />
            <Row label="Address" value={`${data.host}:${data.port}`} mono />
            <Row label="Registered" value={formatTimestamp(data.registeredAt)} />
            <Row label="Last heartbeat" value={formatTimestamp(data.lastHeartbeatAt)} />
          </dl>
          <div className="mt-4">
            <Meter label="Capacity in use" pct={utilization} />
          </div>
        </Panel>

        <Panel title="Jobs on this worker">
          {workerJobs.length === 0 ? (
            <EmptyState message="No jobs currently assigned to this worker." />
          ) : (
            <ul className="divide-y" style={{ borderColor: "var(--border-hairline)" }}>
              {workerJobs.slice(0, 15).map((job) => (
                <li key={job.jobId} className="flex items-center gap-3 py-2 text-sm">
                  <StatusBadge status={job.status} />
                  <Link href={`/jobs/${job.jobId}`} className="truncate hover:underline">
                    {job.name}
                  </Link>
                  <span className="ml-auto text-xs" style={{ color: "var(--text-muted)" }}>
                    {timeAgo(job.createdAt)}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>
    </div>
  );
}

function Row({ label, value, mono }: { label: string; value: string; mono?: boolean }) {
  return (
    <div className="flex items-baseline justify-between gap-4">
      <dt style={{ color: "var(--text-secondary)" }}>{label}</dt>
      <dd className={mono ? "font-mono text-xs" : ""}>{value}</dd>
    </div>
  );
}
