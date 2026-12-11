"use client";
// Nudges from fixed rules, each with the events it came from ("Why?").
import { useState } from "react";
import type { Nudge } from "@/lib/types";
import { clockOf, dateOf } from "./bits";

const KIND_WORDS: Record<string, string> = {
  dose_taken: "Dose taken",
  missed_dose: "Dose missed",
  scam_flagged: "Scam stopped",
  scam_high: "Scam warning",
  red_flag: "Health warning",
  task_declined: "Lesson declined",
  task_stopped: "Lesson stopped partway",
};

export function NudgeItem({ nudge }: { nudge: Nudge }) {
  const [open, setOpen] = useState(false);
  const tone = nudge.severity === "high" ? "border-bad/40 bg-bad-soft" : nudge.severity === "warn" ? "border-warn/30 bg-warn-soft" : "border-line bg-ivory";
  return (
    <li className={`rounded-2xl border px-4 py-3 ${tone}`}>
      <div className="flex items-start justify-between gap-3">
        <p className="text-base">
          <span className="mr-2 font-medium text-terracotta-deep">Saarthi noticed</span>
          {nudge.text}
        </p>
        <button type="button" onClick={() => setOpen(!open)} aria-expanded={open} className="shrink-0 rounded-full px-3 py-1 text-sm text-brown underline decoration-terracotta/40 underline-offset-4 hover:bg-peach">
          {open ? "Hide" : "Why?"}
        </button>
      </div>
      {open && (
        <ul className="mt-2 space-y-1 border-l-2 border-terracotta/40 pl-3 text-sm text-muted">
          {nudge.evidence.map((e) => (
            <li key={e.id} className="tnum">
              {dateOf(e.ts)}, {clockOf(e.ts)}: {KIND_WORDS[e.kind] ?? e.kind}
            </li>
          ))}
        </ul>
      )}
    </li>
  );
}

export function NudgeList({ nudges }: { nudges: Nudge[] }) {
  if (!nudges.length) return <p className="text-muted">Nothing stands out this week.</p>;
  return (
    <ul className="space-y-3">
      {nudges.map((n) => (
        <NudgeItem key={n.kind + n.text} nudge={n} />
      ))}
    </ul>
  );
}
