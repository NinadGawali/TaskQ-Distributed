"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";

const NAV = [
  { href: "/", label: "Dashboard" },
  { href: "/jobs", label: "Jobs" },
  { href: "/jobs/submit", label: "Submit Job" },
  { href: "/workers", label: "Workers" },
  { href: "/metrics", label: "Metrics" },
  { href: "/history", label: "Execution History" },
  { href: "/logs", label: "Logs" },
  { href: "/settings", label: "Settings" },
];

export function Sidebar() {
  const pathname = usePathname();

  return (
    <nav
      className="flex w-56 shrink-0 flex-col border-r p-3 hairline"
      style={{ backgroundColor: "var(--surface-1)" }}
    >
      <div className="mb-6 px-2 pt-2">
        <div className="text-lg font-semibold tracking-tight">TaskQ</div>
        <div className="text-xs" style={{ color: "var(--text-muted)" }}>
          Distributed Scheduler
        </div>
      </div>
      <ul className="space-y-0.5">
        {NAV.map((item) => {
          const active =
            item.href === "/" ? pathname === "/" : pathname.startsWith(item.href);
          return (
            <li key={item.href}>
              <Link
                href={item.href}
                className="block rounded px-3 py-2 text-sm transition-colors"
                style={{
                  backgroundColor: active ? "var(--surface-2)" : "transparent",
                  color: active ? "var(--text-primary)" : "var(--text-secondary)",
                  borderLeft: active ? "2px solid var(--series-1)" : "2px solid transparent",
                }}
              >
                {item.label}
              </Link>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
