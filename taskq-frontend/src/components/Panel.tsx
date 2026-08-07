import type { ReactNode } from "react";

export function Panel({
  title,
  actions,
  children,
  className = "",
}: {
  title?: string;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <section className={`panel ${className}`}>
      {title && (
        <header className="flex items-center justify-between border-b px-4 py-3 hairline">
          <h2 className="text-sm font-semibold tracking-wide" style={{ color: "var(--text-secondary)" }}>
            {title}
          </h2>
          {actions}
        </header>
      )}
      <div className="p-4">{children}</div>
    </section>
  );
}

export function StatTile({
  label,
  value,
  hint,
  accent,
}: {
  label: string;
  value: string | number;
  hint?: string;
  accent?: string;
}) {
  return (
    <div className="panel px-4 py-3">
      <div className="text-xs uppercase tracking-wide" style={{ color: "var(--text-muted)" }}>
        {label}
      </div>
      {/* Stat values use proportional figures by design; only aligned columns get tabular-nums. */}
      <div className="mt-1 text-2xl font-semibold" style={{ color: accent ?? "var(--text-primary)" }}>
        {value}
      </div>
      {hint && (
        <div className="mt-0.5 text-xs" style={{ color: "var(--text-muted)" }}>
          {hint}
        </div>
      )}
    </div>
  );
}

/** Horizontal meter for a 0-100 percentage. Always rendered next to its numeric label. */
export function Meter({ label, pct, color }: { label: string; pct: number; color?: string }) {
  const clamped = Math.max(0, Math.min(100, pct));
  return (
    <div>
      <div className="mb-1 flex items-baseline justify-between text-xs">
        <span style={{ color: "var(--text-secondary)" }}>{label}</span>
        <span className="tabular" style={{ color: "var(--text-primary)" }}>
          {clamped.toFixed(1)}%
        </span>
      </div>
      <div
        className="h-2 w-full overflow-hidden rounded"
        style={{ backgroundColor: "var(--gridline)" }}
        role="img"
        aria-label={`${label}: ${clamped.toFixed(1)} percent`}
      >
        <div
          className="h-full rounded"
          style={{ width: `${clamped}%`, backgroundColor: color ?? "var(--series-1)" }}
        />
      </div>
    </div>
  );
}

export function EmptyState({ message }: { message: string }) {
  return (
    <div className="py-10 text-center text-sm" style={{ color: "var(--text-muted)" }}>
      {message}
    </div>
  );
}

export function ErrorState({ message }: { message: string }) {
  return (
    <div
      className="rounded border px-4 py-3 text-sm"
      style={{
        color: "var(--status-critical)",
        borderColor: "var(--status-critical)",
        backgroundColor: "color-mix(in srgb, var(--status-critical) 10%, transparent)",
      }}
    >
      <span aria-hidden="true">✕ </span>
      {message}
    </div>
  );
}
