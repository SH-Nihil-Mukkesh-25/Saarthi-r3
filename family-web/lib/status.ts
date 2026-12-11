// The one-line status of a parent's day, computed from dose rings and today's events.
// Deterministic and template-only, so the family sees the same words the data supports.
import type { DoseRing, FamilyEvent } from "./types";

export type Status = "ok" | "check" | "alert";
export type DayLine = { status: Status; head: string; sub: string };

const IST_OFFSET_MIN = 330;
/** A dose counts as late this many minutes after its time without being marked taken. */
export const LATE_AFTER_MIN = 30;

export function istMinutes(d: Date): number {
  const total = Math.floor(d.getTime() / 60000) + IST_OFFSET_MIN;
  return ((total % 1440) + 1440) % 1440;
}

export function istDayKey(d: Date): string {
  return new Date(d.getTime() + IST_OFFSET_MIN * 60000).toISOString().slice(0, 10);
}

export function hhmmMinutes(hhmm: string): number {
  const [h, m] = hhmm.split(":").map(Number);
  return (h || 0) * 60 + (m || 0);
}

export function clock12(hhmm: string): string {
  const mins = hhmmMinutes(hhmm);
  const h = Math.floor(mins / 60);
  const m = String(mins % 60).padStart(2, "0");
  return `${h % 12 || 12}:${m} ${h < 12 ? "AM" : "PM"}`;
}

export function todaysEvents(events: readonly FamilyEvent[], now: Date): FamilyEvent[] {
  const today = istDayKey(now);
  return events.filter((e) => istDayKey(new Date(e.ts)) === today);
}

function label(e: FamilyEvent | undefined, fallback: string): string {
  const value = e?.params.label;
  return typeof value === "string" && value.trim() ? value : fallback;
}

export function dayStatus(
  elder: string,
  rings: readonly DoseRing[],
  events: readonly FamilyEvent[],
  now: Date,
): DayLine {
  const today = todaysEvents(events, now);
  const find = (kind: string) => today.find((e) => e.kind === kind);

  if (find("red_flag")) {
    return { status: "alert", head: `${elder} may need you: a health warning came up.`, sub: "A call may help." };
  }
  const missed = find("missed_dose");
  const skipped = rings.find((r) => r.status === "skipped" || r.status === "missed");
  if (missed || skipped) {
    const name = missed ? label(missed, "a medicine") : skipped!.label;
    return { status: "alert", head: `${elder} missed ${name}.`, sub: "Saarthi reminded, then marked it missed." };
  }
  if (find("scam_high")) {
    return { status: "alert", head: `${elder} got a likely scam call or message.`, sub: "Saarthi warned on the phone." };
  }
  const minutes = istMinutes(now);
  const late = rings.find(
    (r) => (r.status === "due" || r.status === "snoozed") && minutes - hhmmMinutes(r.scheduled_hhmm) > LATE_AFTER_MIN,
  );
  if (late) {
    return {
      status: "check",
      head: `${elder} is fine, with one thing to check.`,
      sub: `${late.label} at ${clock12(late.scheduled_hhmm)} is not marked taken yet.`,
    };
  }
  if (find("scam_flagged")) {
    return { status: "check", head: `${elder} is fine, with one thing to check.`, sub: "Saarthi stopped a scam message today." };
  }
  return {
    status: "ok",
    head: `${elder} is doing well today.`,
    sub: rings.length ? "Every medicine due so far is taken." : "Nothing needs you right now.",
  };
}
