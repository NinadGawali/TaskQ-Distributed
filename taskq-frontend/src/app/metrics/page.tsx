"use client";

import useSWR from "swr";
import { api } from "@/lib/api";
import { formatDuration } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Meter, Panel, StatTile } from "@/components/Panel";
import { StatusDistribution } from "@/components/StatusDistribution";

export default function MetricsPage() {
  const [pollInterval] = usePollInterval();
  const { data, error } = useSWR("metrics", () => api.dashboard(), {
    refreshInterval: pollInterval,
  });

  if (error) return <ErrorState message={(error as Error).message} />;
  if (!data) return <EmptyState message="Loading metrics…" />;

  const resources = data.workers.resourceAverages ?? {};

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-semibold">Metrics</h1>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <StatTile
          label="Success Rate"
          value={`${data.successRatePct.toFixed(1)}%`}
          accent="var(--status-good)"
        />
        <StatTile
          label="Failure Rate"
          value={`${data.failureRatePct.toFixed(1)}%`}
          accent="var(--status-critical)"
        />
        <StatTile label="Avg Execution" value={formatDuration(data.avgExecutionTimeMs)} />
        <StatTile label="Avg Queue Wait" value={formatDuration(data.avgQueueWaitMs)} />
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Panel title="Jobs by Status">
          <StatusDistribution
            totals={{
              queued: data.totals.queued,
              assigned: data.totals.assigned,
              running: data.totals.running,
              retrying: data.totals.retrying,
              succeeded: data.totals.succeeded,
              failed: data.totals.failed,
              cancelled: data.totals.cancelled,
            }}
          />
        </Panel>

        <Panel title="Cluster Resources">
          <div className="space-y-3">
            <Meter label="Worker utilization" pct={data.workers.utilizationPct} />
            <Meter label="CPU (avg across workers)" pct={resources.cpuUsagePct ?? 0} />
            <Meter label="Memory (avg across workers)" pct={resources.memoryUsagePct ?? 0} />
            <Meter label="Disk (avg across workers)" pct={resources.diskUsagePct ?? 0} />
          </div>
          <dl className="mt-4 space-y-2 text-sm">
            <MetricRow label="Queue depth" value={data.queueSize} />
            <MetricRow label="Running containers" value={data.workers.runningContainers} />
            <MetricRow label="Total retries" value={data.totalRetries} />
            <MetricRow label="Active strategy" value={data.activeStrategy ?? "—"} />
          </dl>
        </Panel>
      </div>
    </div>
  );
}

function MetricRow({ label, value }: { label: string; value: string | number }) {
  return (
    <div className="flex justify-between">
      <dt style={{ color: "var(--text-secondary)" }}>{label}</dt>
      <dd className="tabular">{value}</dd>
    </div>
  );
}
