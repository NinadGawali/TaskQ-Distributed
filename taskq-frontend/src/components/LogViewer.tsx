import type { LogEntry } from "@/lib/types";

/** Level colours reuse the fixed status palette; the level text is always shown alongside. */
const LEVEL_COLOR: Record<string, string> = {
  ERROR: "var(--status-critical)",
  WARN: "var(--status-warning)",
  INFO: "var(--text-secondary)",
};

export function LogViewer({
  entries,
  showJobColumn = false,
}: {
  entries: LogEntry[];
  showJobColumn?: boolean;
}) {
  if (entries.length === 0) {
    return (
      <div className="py-8 text-center text-sm" style={{ color: "var(--text-muted)" }}>
        No log output captured.
      </div>
    );
  }

  return (
    <div
      className="max-h-[32rem] overflow-auto rounded p-3 font-mono text-xs leading-relaxed"
      style={{ backgroundColor: "var(--surface-2)" }}
    >
      {entries.map((entry) => (
        <div key={entry.id} className="mb-2">
          <div className="mb-0.5 flex flex-wrap items-center gap-2 text-[11px]">
            <span style={{ color: LEVEL_COLOR[entry.logLevel] ?? "var(--text-muted)" }}>
              [{entry.logLevel}]
            </span>
            <span style={{ color: "var(--text-muted)" }}>
              attempt {entry.attemptNumber}
            </span>
            {showJobColumn && (
              <span style={{ color: "var(--series-1)" }}>{entry.jobName}</span>
            )}
            <span style={{ color: "var(--text-muted)" }}>
              {new Date(entry.loggedAt).toLocaleString()}
            </span>
          </div>
          {/* pre-wrap keeps container output's own line breaks and indentation intact. */}
          <pre className="whitespace-pre-wrap break-words" style={{ color: "var(--text-primary)" }}>
            {entry.content}
          </pre>
        </div>
      ))}
    </div>
  );
}
