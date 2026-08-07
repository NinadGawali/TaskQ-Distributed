"use client";

import useSWR from "swr";
import Link from "next/link";
import { api } from "@/lib/api";
import { formatDuration, timeAgo } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Meter, Panel, StatTile } from "@/components/Panel";
import { StatusDistribution } from "@/components/StatusDistribution";
import { StatusBadge } from "@/components/StatusBadge";
import type { JobStatus } from "@/lib/types";

export default function DashboardPage() {
  const [pollInterval] = usePollInterval();
  const { data, error, isLoading } = useSWR("dashboard", () => api.dashboard(), {
    refreshInterval: pollInterval,
  });

  if (error) return <ErrorState message={(error as Error).message} />;
  if (isLoading || !data) return <EmptyState message="Loading dashboard…" />;

  const { totals, workers } = data;
  const resources = workers.resourceAverages ?? {};

  return (
    <div className="space-y-6">
      <header className="flex items-baseline justify-between">
        <h1 className="text-xl font-semibold">Dashboard</h1>
        <span className="text-xs" style={{ color: "var(--text-muted)" }}>
          refreshing every {pollInterval / 1000}s
        </span>
      </header>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-3 lg:grid-cols-6">
        <StatTile label="Total Jobs" value={totals.total} />
        <StatTile label="Queued" value={totals.queued} hint={`queue depth ${data.queueSize}`} />
        <StatTile label="Running" value={totals.running} accent="var(--series-1)" />
        <StatTile label="Succeeded" value={totals.succeeded} accent="var(--status-good)" />
        <StatTile label="Failed" value={totals.failed} accent="var(--status-critical)" />
        <StatTile label="Cancelled" value={totals.cancelled} />
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <Panel title="Jobs by Status" className="lg:col-span-2">
          <StatusDistribution
            totals={{
              queued: totals.queued,
              assigned: totals.assigned,
              running: totals.running,
              retrying: totals.retrying,
              succeeded: totals.succeeded,
              failed: totals.failed,
              cancelled: totals.cancelled,
            }}
          />
        </Panel>

        <Panel title="Throughput">
          <dl className="space-y-3 text-sm">
            <Row label="Success rate" value={`${data.successRatePct.toFixed(1)}%`} />
            <Row label="Failure rate" value={`${data.failureRatePct.toFixed(1)}%`} />
            <Row label="Avg execution" value={formatDuration(data.avgExecutionTimeMs)} />
            <Row label="Avg queue wait" value={formatDuration(data.avgQueueWaitMs)} />
            <Row label="Total retries" value={String(data.totalRetries)} />
            <Row label="Active strategy" value={data.activeStrategy ?? "—"} />
          </dl>
        </Panel>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <Panel title="Workers">
          <div className="mb-4 grid grid-cols-3 gap-2 text-center">
            <Mini label="Online" value={workers.online} color="var(--status-good)" />
            <Mini label="Offline" value={workers.offline} color="var(--status-critical)" />
            <Mini label="Containers" value={workers.runningContainers} />
          </div>
          <div className="space-y-3">
            <Meter label="Worker utilization" pct={workers.utilizationPct} />
            <Meter label="CPU (avg)" pct={resources.cpuUsagePct ?? 0} />
            <Meter label="Memory (avg)" pct={resources.memoryUsagePct ?? 0} />
            <Meter label="Disk (avg)" pct={resources.diskUsagePct ?? 0} />
          </div>
        </Panel>

        <Panel title="Recent Activity" className="lg:col-span-2">
          {data.recentActivity.length === 0 ? (
            <EmptyState message="No activity yet." />
          ) : (
            <ul className="divide-y" style={{ borderColor: "var(--border-hairline)" }}>
              {data.recentActivity.slice(0, 10).map((item, index) => (
                <li key={`${item.jobId}-${index}`} className="flex items-center gap-3 py-2 text-sm">
                  <StatusBadge status={item.type as JobStatus} />
                  <Link href={`/jobs/${item.jobId}`} className="truncate hover:underline">
                    {item.jobName}
                  </Link>
                  <span className="ml-auto shrink-0 text-xs" style={{ color: "var(--text-muted)" }}>
                    {timeAgo(item.at)}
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

function Row({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-baseline justify-between">
      <dt style={{ color: "var(--text-secondary)" }}>{label}</dt>
      <dd className="tabular font-medium">{value}</dd>
    </div>
  );
}

function Mini({ label, value, color }: { label: string; value: number; color?: string }) {
  return (
    <div>
      <div className="text-xl font-semibold" style={{ color: color ?? "var(--text-primary)" }}>
        {value}
      </div>
      <div className="text-xs" style={{ color: "var(--text-muted)" }}>
        {label}
      </div>
    </div>
  );
}
