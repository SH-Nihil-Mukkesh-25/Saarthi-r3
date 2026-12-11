// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Maga port M2 /history: every family event, grouped by day (India time) and filtered by kind.
import type { FamilyEvent } from "./types";

export type HistoryFilter = "all" | "medicine" | "safety" | "lessons";
export const HISTORY_FILTERS: readonly HistoryFilter[] = ["all", "medicine", "safety", "lessons"];

const GROUP: Record<string, Exclude<HistoryFilter, "all">> = {
  dose_taken: "medicine",
  dose_snoozed: "medicine",
  missed_dose: "medicine",
  scam_flagged: "safety",
  scam_high: "safety",
  red_flag: "safety",
  task_sent: "lessons",
  task_accepted: "lessons",
  task_declined: "lessons",
  task_stopped: "lessons",
  task_done: "lessons",
  skill_learned: "lessons",
};

export function matches(e: FamilyEvent, f: HistoryFilter): boolean {
  return f === "all" || GROUP[e.kind] === f;
}

/** YYYY-MM-DD of the event in India time. */
export function istDay(iso: string): string {
  return new Date(iso).toLocaleDateString("en-CA", { timeZone: "Asia/Kolkata" });
}

/** Days newest first; events within a day newest first. Duplicate ids (a page overlap) dropped. */
export function byDay(events: readonly FamilyEvent[], f: HistoryFilter): { day: string; events: FamilyEvent[] }[] {
  const seen = new Set<string>();
  const days = new Map<string, FamilyEvent[]>();
  const sorted = [...events].sort((a, b) => b.ts.localeCompare(a.ts));
  for (const e of sorted) {
    if (seen.has(e.id) || !matches(e, f)) continue;
    seen.add(e.id);
    const d = istDay(e.ts);
    days.set(d, [...(days.get(d) ?? []), e]);
  }
  return [...days].map(([day, list]) => ({ day, events: list }));
}
