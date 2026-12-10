// The day as a gentle arc from 6 AM to 11 PM (India time): lit up to now, with a mark for each
// thing that happened and each dose still due. Hover or focus a mark for its words.
import { AlertTriangle, BookOpen, Check, HeartPulse, Pill, ShieldAlert, X } from "lucide-react";
import { istMinutes } from "@/lib/status";
import { PATH_END, PATH_START, dayMarks, pathFraction, type Mark, type MarkKind } from "@/lib/timeline";
import type { DoseRing, FamilyEvent } from "@/lib/types";

const ICON: Record<MarkKind, typeof Check> = {
  taken: Check,
  missed: X,
  due: Pill,
  scam: ShieldAlert,
  health: HeartPulse,
  lesson: BookOpen,
  other: AlertTriangle,
};
const TONE: Record<MarkKind, string> = {
  taken: "bg-sage text-white",
  missed: "bg-bad text-white",
  scam: "bg-terracotta text-white",
  health: "bg-bad text-white",
  due: "bg-card text-warn ring-2 ring-warn",
  lesson: "bg-card text-brown ring-1 ring-brown/40",
  other: "bg-card text-muted ring-1 ring-line",
};
const STEPS = 40;

export function DayPath({
  rings,
  events,
  now,
  compact = false,
}: {
  rings: DoseRing[];
  events: FamilyEvent[];
  now: Date;
  compact?: boolean;
}) {
  const height = compact ? 56 : 110;
  const amp = compact ? 14 : 30;
  const base = compact ? 40 : 76;
  const y = (f: number) => base - amp * Math.sin(Math.PI * f);
  const line = Array.from({ length: STEPS + 1 }, (_, i) => `${i ? "L" : "M"}${(i / STEPS) * 1000} ${y(i / STEPS).toFixed(1)}`).join(" ");
  const nowF = pathFraction(istMinutes(now));
  const litSteps = Math.round(nowF * STEPS);
  const lit = Array.from({ length: litSteps + 1 }, (_, i) => `${i ? "L" : "M"}${(i / STEPS) * 1000} ${y(i / STEPS).toFixed(1)}`).join(" ");
  const marks = dayMarks(rings, events, now);
  const minutes = istMinutes(now);

  return (
    <div className="relative w-full" style={{ height: height + (compact ? 0 : 24) }}>
      <svg viewBox={`0 0 1000 ${height}`} preserveAspectRatio="none" className="absolute inset-x-0 top-0 w-full" style={{ height }} aria-hidden>
        <path d={line} fill="none" stroke="var(--color-line)" strokeWidth={compact ? 2 : 3} vectorEffect="non-scaling-stroke" />
        {minutes > PATH_START && litSteps > 0 && (
          <path d={lit} pathLength={1} className="path-draw" fill="none" stroke="var(--color-terracotta)" strokeWidth={compact ? 3 : 4} strokeLinecap="round" vectorEffect="non-scaling-stroke" />
        )}
      </svg>
      {minutes > PATH_START && minutes < PATH_END && (
        <span className="absolute z-20 size-3 -translate-x-1/2 -translate-y-1/2 rounded-full bg-terracotta ring-2 ring-card" style={{ left: `${nowF * 100}%`, top: y(nowF) }} title="Now" />
      )}
      <ul aria-label="Today so far">
        {marks.map((m: Mark, i) => {
          const f = pathFraction(m.min);
          const Icon = ICON[m.kind];
          return (
            <li key={`${m.min}-${m.kind}-${i}`} className="absolute z-10 -translate-x-1/2 -translate-y-1/2" style={{ left: `${f * 100}%`, top: y(f) }}>
              <span tabIndex={0} title={m.label} className={`grid place-items-center rounded-full ${compact ? "size-5" : "size-7"} ${TONE[m.kind]}`}>
                <Icon className={compact ? "size-3" : "size-3.5"} strokeWidth={2.5} aria-hidden />
                <span className="sr-only">{m.label}</span>
              </span>
            </li>
          );
        })}
      </ul>
      {!compact && (
        <div className="absolute inset-x-0 bottom-0 flex justify-between text-xs text-muted" aria-hidden>
          <span>6 AM</span>
          <span>Noon</span>
          <span>6 PM</span>
          <span>11 PM</span>
        </div>
      )}
    </div>
  );
}
