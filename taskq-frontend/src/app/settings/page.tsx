"use client";

import { API_BASE } from "@/lib/api";
import { DEFAULT_POLL_INTERVAL_MS, usePollInterval } from "@/lib/useSettings";
import { Panel } from "@/components/Panel";

const OPTIONS = [2000, 5000, 10000, 30000];

export default function SettingsPage() {
  const [pollInterval, setPollInterval] = usePollInterval();

  return (
    <div className="max-w-2xl space-y-4">
      <h1 className="text-xl font-semibold">Settings</h1>

      <Panel title="Dashboard">
        <label className="block text-sm">
          <span className="mb-1 block text-xs" style={{ color: "var(--text-secondary)" }}>
            Refresh interval
          </span>
          <select
            value={pollInterval}
            onChange={(event) => setPollInterval(Number(event.target.value))}
            className="rounded border px-3 py-1.5 text-sm outline-none hairline"
            style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
          >
            {OPTIONS.map((ms) => (
              <option key={ms} value={ms}>
                {ms / 1000}s{ms === DEFAULT_POLL_INTERVAL_MS ? " (default)" : ""}
              </option>
            ))}
          </select>
        </label>
        <p className="mt-2 text-xs" style={{ color: "var(--text-muted)" }}>
          V1 uses REST polling rather than push (see docs/10-frontend-design.md). The default
          matches the 5s worker heartbeat cadence. Stored in your browser only.
        </p>
      </Panel>

      <Panel title="Connection">
        <dl className="space-y-2 text-sm">
          <div className="flex justify-between gap-4">
            <dt style={{ color: "var(--text-secondary)" }}>Scheduler API</dt>
            <dd className="font-mono text-xs">{API_BASE}</dd>
          </div>
        </dl>
        <p className="mt-2 text-xs" style={{ color: "var(--text-muted)" }}>
          Change with NEXT_PUBLIC_TASKQ_API_BASE in .env.local, then restart the dev server.
        </p>
      </Panel>
    </div>
  );
}
