"use client";

import { useEffect, useState } from "react";

const STORAGE_KEY = "taskq.pollIntervalMs";
export const DEFAULT_POLL_INTERVAL_MS = 5000;

/**
 * Poll interval is the V1 real-time mechanism (docs/10-frontend-design.md) — REST-only, no
 * SSE/WebSocket. Stored client-side only; nothing here touches the Scheduler.
 */
export function usePollInterval(): [number, (ms: number) => void] {
  const [interval, setIntervalState] = useState(DEFAULT_POLL_INTERVAL_MS);

  useEffect(() => {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    if (stored) {
      const parsed = Number(stored);
      if (Number.isFinite(parsed) && parsed >= 1000) setIntervalState(parsed);
    }
  }, []);

  const update = (ms: number) => {
    setIntervalState(ms);
    window.localStorage.setItem(STORAGE_KEY, String(ms));
  };

  return [interval, update];
}
