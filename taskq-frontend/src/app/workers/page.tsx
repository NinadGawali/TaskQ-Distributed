"use client";

import useSWR from "swr";
import Link from "next/link";
import { api } from "@/lib/api";
import { shortId, timeAgo } from "@/lib/format";
import { usePollInterval } from "@/lib/useSettings";
import { EmptyState, ErrorState, Panel } from "@/components/Panel";
import { StatusBadge } from "@/components/StatusBadge";

export default function WorkersPage() {
  const [pollInterval] = usePollInterval();
  const { data, error, isLoading } = useSWR("workers", () => api.workers(), {
    refreshInterval: pollInterval,
  });

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-semibold">Workers</h1>
      <Panel>
        {error ? (
          <ErrorState message={(error as Error).message} />
        ) : isLoading || !data ? (
          <EmptyState message="Loading workers…" />
        ) : data.content.length === 0 ? (
          <EmptyState message="No workers have registered yet." />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead>
                <tr style={{ color: "var(--text-muted)" }} className="text-xs uppercase">
                  <th className="pb-2 pr-4 font-medium">Name</th>
                  <th className="pb-2 pr-4 font-medium">Status</th>
                  <th className="pb-2 pr-4 font-medium">Address</th>
                  <th className="pb-2 pr-4 font-medium">Load</th>
                  <th className="pb-2 pr-4 font-medium">Version</th>
                  <th className="pb-2 font-medium">Last Heartbeat</th>
                </tr>
              </thead>
              <tbody className="divide-y" style={{ borderColor: "var(--border-hairline)" }}>
                {data.content.map((worker) => {
                  const pct =
                    worker.maxConcurrency === 0
                      ? 0
                      : (worker.currentLoad / worker.maxConcurrency) * 100;
                  return (
                    <tr key={worker.workerId}>
                      <td className="py-2 pr-4">
                        <Link href={`/workers/${worker.workerId}`} className="hover:underline">
                          {worker.name}
                        </Link>
                        <div className="font-mono text-xs" style={{ color: "var(--text-muted)" }}>
                          {shortId(worker.workerId, 12)}
                        </div>
                      </td>
                      <td className="py-2 pr-4">
                        <StatusBadge status={worker.status} kind="worker" />
                      </td>
                      <td className="py-2 pr-4 font-mono text-xs" style={{ color: "var(--text-secondary)" }}>
                        {worker.host}:{worker.port}
                      </td>
                      <td className="py-2 pr-4">
                        <div className="flex items-center gap-2">
                          <div
                            className="h-1.5 w-20 overflow-hidden rounded"
                            style={{ backgroundColor: "var(--gridline)" }}
                          >
                            <div
                              className="h-full"
                              style={{
                                width: `${pct}%`,
                                backgroundColor: "var(--series-1)",
                              }}
                            />
                          </div>
                          <span className="tabular text-xs">
                            {worker.currentLoad}/{worker.maxConcurrency}
                          </span>
                        </div>
                      </td>
                      <td className="py-2 pr-4 text-xs" style={{ color: "var(--text-secondary)" }}>
                        {worker.version ?? "—"}
                      </td>
                      <td className="py-2 text-xs" style={{ color: "var(--text-muted)" }}>
                        {timeAgo(worker.lastHeartbeatAt)}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
    </div>
  );
}
