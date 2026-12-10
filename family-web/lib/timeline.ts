// Marks on the day path (6 AM to 11 PM, India time): today's events plus doses still due.
import { hhmmMinutes, istMinutes, todaysEvents } from "./status";
import type { DoseRing, FamilyEvent } from "./types";
import { eventWords } from "./words";

export type MarkKind = "taken" | "missed" | "due" | "scam" | "health" | "lesson" | "other";
export type Mark = { min: number; kind: MarkKind; label: string };

export const PATH_START = 6 * 60;
export const PATH_END = 23 * 60;

const KIND: Record<string, MarkKind> = {
  dose_taken: "taken",
  missed_dose: "missed",
  dose_snoozed: "due",
  scam_flagged: "scam",
  scam_high: "scam",
  red_flag: "health",
  task_accepted: "lesson",
  task_done: "lesson",
  skill_learned: "lesson",
};

export function dayMarks(rings: readonly DoseRing[], events: readonly FamilyEvent[], now: Date): Mark[] {
  const today = todaysEvents(events, now);
  const taken = new Set(today.filter((e) => e.kind === "dose_taken").map((e) => e.params.label));
  const fromEvents: Mark[] = today
    .filter((e) => KIND[e.kind])
    .map((e) => ({ min: istMinutes(new Date(e.ts)), kind: KIND[e.kind], label: eventWords(e) }));
  const due: Mark[] = rings
    .filter((r) => (r.status === "due" || r.status === "snoozed") && !taken.has(r.label))
    .map((r) => ({ min: hhmmMinutes(r.scheduled_hhmm), kind: "due", label: `${r.label} due` }));
  return [...fromEvents, ...due].sort((a, b) => a.min - b.min);
}

/** 0..1 position of a minute of the day along the path, clamped to the path's ends. */
export function pathFraction(min: number): number {
  return Math.min(1, Math.max(0, (min - PATH_START) / (PATH_END - PATH_START)));
}
