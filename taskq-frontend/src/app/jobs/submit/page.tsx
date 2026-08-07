"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { api, TaskqApiError } from "@/lib/api";
import { ErrorState, Panel } from "@/components/Panel";

const IMAGES = [
  "taskq/sleep-simulator",
  "taskq/image-resizer",
  "taskq/pdf-generator",
  "taskq/csv-processor",
  "taskq/prime-calculator",
  "taskq/compression-util",
  "taskq/json-validator",
  "taskq/matrix-multiplier",
  "taskq/report-generator",
  "taskq/log-analyzer",
];

const STRATEGIES = ["", "FIRST_AVAILABLE", "ROUND_ROBIN", "LEAST_LOADED", "PRIORITY"];
const RETRY_TYPES = ["NONE", "FIXED_DELAY", "EXPONENTIAL_BACKOFF"];

export default function SubmitJobPage() {
  const router = useRouter();
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [form, setForm] = useState({
    name: "sleep-demo",
    description: "Submitted from the TaskQ dashboard",
    dockerImage: IMAGES[0],
    dockerTag: "1.0.0",
    priority: 1,
    schedulingStrategy: "LEAST_LOADED",
    payloadText: '{\n  "durationSeconds": 5,\n  "simulateFailure": false\n}',
    retryType: "EXPONENTIAL_BACKOFF",
    maxRetries: 2,
    initialDelayMs: 1000,
    maxDelayMs: 10000,
  });

  const update = <K extends keyof typeof form>(key: K, value: (typeof form)[K]) =>
    setForm((previous) => ({ ...previous, [key]: value }));

  async function onSubmit(event: React.FormEvent) {
    event.preventDefault();
    setError(null);

    // Validate the payload here so a JSON typo surfaces inline rather than as a 400 from the
    // Scheduler — mirrors the backend's @Valid constraints (docs/10-frontend-design.md).
    let payload: Record<string, unknown>;
    try {
      payload = form.payloadText.trim() ? JSON.parse(form.payloadText) : {};
    } catch {
      setError("Payload is not valid JSON.");
      return;
    }
    if (!form.name.trim()) return setError("Name is required.");
    if (!form.dockerImage.trim()) return setError("Docker image is required.");
    if (!form.dockerTag.trim()) return setError("Docker tag is required.");

    setSubmitting(true);
    try {
      const created = await api.submitJob({
        name: form.name.trim(),
        description: form.description.trim(),
        dockerImage: form.dockerImage.trim(),
        dockerTag: form.dockerTag.trim(),
        payload,
        priority: Number(form.priority),
        schedulingStrategy: form.schedulingStrategy || null,
        retryPolicy: {
          type: form.retryType,
          maxRetries: Number(form.maxRetries),
          initialDelayMs: Number(form.initialDelayMs),
          maxDelayMs: Number(form.maxDelayMs),
        },
      });
      router.push(`/jobs/${created.jobId}`);
    } catch (cause) {
      setError(cause instanceof TaskqApiError ? cause.message : String(cause));
      setSubmitting(false);
    }
  }

  return (
    <div className="max-w-3xl space-y-4">
      <h1 className="text-xl font-semibold">Submit Job</h1>
      {error && <ErrorState message={error} />}

      <form onSubmit={onSubmit} className="space-y-4">
        <Panel title="Job">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Name">
              <Input value={form.name} onChange={(v) => update("name", v)} />
            </Field>
            <Field label="Priority (higher runs first)">
              <Input
                type="number"
                value={String(form.priority)}
                onChange={(v) => update("priority", Number(v) as never)}
              />
            </Field>
            <Field label="Description" className="sm:col-span-2">
              <Input value={form.description} onChange={(v) => update("description", v)} />
            </Field>
          </div>
        </Panel>

        <Panel title="Container">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Docker Image">
              <select
                value={form.dockerImage}
                onChange={(event) => update("dockerImage", event.target.value)}
                className="w-full rounded border px-3 py-1.5 text-sm outline-none hairline"
                style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
              >
                {IMAGES.map((image) => (
                  <option key={image} value={image}>
                    {image}
                  </option>
                ))}
              </select>
            </Field>
            <Field label="Docker Tag">
              <Input value={form.dockerTag} onChange={(v) => update("dockerTag", v)} />
            </Field>
            <Field label="Payload (JSON)" className="sm:col-span-2">
              <textarea
                value={form.payloadText}
                onChange={(event) => update("payloadText", event.target.value)}
                rows={6}
                spellCheck={false}
                className="w-full rounded border px-3 py-2 font-mono text-xs outline-none hairline"
                style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
              />
            </Field>
          </div>
        </Panel>

        <Panel title="Scheduling & Retries">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Scheduling Strategy">
              <select
                value={form.schedulingStrategy}
                onChange={(event) => update("schedulingStrategy", event.target.value)}
                className="w-full rounded border px-3 py-1.5 text-sm outline-none hairline"
                style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
              >
                {STRATEGIES.map((strategy) => (
                  <option key={strategy || "default"} value={strategy}>
                    {strategy || "Use server default"}
                  </option>
                ))}
              </select>
            </Field>
            <Field label="Retry Policy">
              <select
                value={form.retryType}
                onChange={(event) => update("retryType", event.target.value)}
                className="w-full rounded border px-3 py-1.5 text-sm outline-none hairline"
                style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
              >
                {RETRY_TYPES.map((type) => (
                  <option key={type} value={type}>
                    {type}
                  </option>
                ))}
              </select>
            </Field>
            <Field label="Max Retries">
              <Input
                type="number"
                value={String(form.maxRetries)}
                onChange={(v) => update("maxRetries", Number(v) as never)}
              />
            </Field>
            <Field label="Initial Delay (ms)">
              <Input
                type="number"
                value={String(form.initialDelayMs)}
                onChange={(v) => update("initialDelayMs", Number(v) as never)}
              />
            </Field>
            <Field label="Max Delay (ms)">
              <Input
                type="number"
                value={String(form.maxDelayMs)}
                onChange={(v) => update("maxDelayMs", Number(v) as never)}
              />
            </Field>
          </div>
        </Panel>

        <button
          type="submit"
          disabled={submitting}
          className="rounded px-4 py-2 text-sm font-medium disabled:opacity-50"
          style={{ backgroundColor: "var(--series-1)", color: "#fff" }}
        >
          {submitting ? "Submitting…" : "Submit Job"}
        </button>
      </form>
    </div>
  );
}

function Field({
  label,
  children,
  className = "",
}: {
  label: string;
  children: React.ReactNode;
  className?: string;
}) {
  return (
    <label className={`block ${className}`}>
      <span className="mb-1 block text-xs" style={{ color: "var(--text-secondary)" }}>
        {label}
      </span>
      {children}
    </label>
  );
}

function Input({
  value,
  onChange,
  type = "text",
}: {
  value: string;
  onChange: (value: string) => void;
  type?: string;
}) {
  return (
    <input
      type={type}
      value={value}
      onChange={(event) => onChange(event.target.value)}
      className="w-full rounded border px-3 py-1.5 text-sm outline-none hairline"
      style={{ backgroundColor: "var(--surface-2)", color: "var(--text-primary)" }}
    />
  );
}
