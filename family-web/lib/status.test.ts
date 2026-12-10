import { describe, expect, it } from "vitest";
import { dayStatus, istDayKey, istMinutes, todaysEvents } from "./status";
import type { DoseRing, FamilyEvent } from "./types";

// 2026-12-11 10:00 IST
const NOW = new Date("2026-12-11T04:30:00Z");

const ev = (kind: string, isoUtc: string, params: Record<string, unknown> = {}): FamilyEvent => ({
  id: kind + isoUtc,
  ts: isoUtc,
  kind,
  severity: "info",
  summary_key: "x.y",
  params,
});
const ring = (label: string, hhmm: string, status: DoseRing["status"]): DoseRing => ({
  label,
  scheduled_hhmm: hhmm,
  status,
});

describe("India time helpers", () => {
  it("gives minutes and the day in India time", () => {
    expect(istMinutes(NOW)).toBe(600);
    expect(istDayKey(new Date("2026-12-10T19:00:00Z"))).toBe("2026-12-11");
  });

  it("keeps only today's events in India time", () => {
    const events = [ev("dose_taken", "2026-12-10T18:00:00Z"), ev("dose_taken", "2026-12-11T01:00:00Z")];
    expect(todaysEvents(events, NOW).map((e) => e.ts)).toEqual(["2026-12-11T01:00:00Z"]);
  });
});

describe("day status", () => {
  it("is ok when every due dose is taken", () => {
    const s = dayStatus("Amma", [ring("BP", "08:00", "taken")], [], NOW);
    expect(s.status).toBe("ok");
    expect(s.head).toBe("Amma is doing well today.");
  });

  it("asks to check a dose more than 30 minutes past its time", () => {
    const s = dayStatus("Amma", [ring("BP", "09:00", "due")], [], NOW);
    expect(s.status).toBe("check");
    expect(s.sub).toBe("BP at 9:00 AM is not marked taken yet.");
  });

  it("does not worry about a dose that is not late yet", () => {
    expect(dayStatus("Amma", [ring("BP", "09:45", "due")], [], NOW).status).toBe("ok");
  });

  it("raises an alert for a missed dose today", () => {
    const events = [ev("missed_dose", "2026-12-11T03:00:00Z", { label: "Sugar" })];
    const s = dayStatus("Amma", [], events, NOW);
    expect(s.status).toBe("alert");
    expect(s.head).toBe("Amma missed Sugar.");
  });

  it("raises an alert for a health warning before anything else", () => {
    const events = [
      ev("missed_dose", "2026-12-11T03:00:00Z", { label: "Sugar" }),
      ev("red_flag", "2026-12-11T03:30:00Z"),
    ];
    expect(dayStatus("Amma", [], events, NOW).head).toBe("Amma may need you: a health warning came up.");
  });

  it("asks to check after a scam message today", () => {
    const events = [ev("scam_flagged", "2026-12-11T02:00:00Z", { source: "sms" })];
    expect(dayStatus("Amma", [], events, NOW).status).toBe("check");
  });

  it("ignores yesterday's trouble", () => {
    const events = [ev("red_flag", "2026-12-10T10:00:00Z")];
    expect(dayStatus("Amma", [], events, NOW).status).toBe("ok");
  });
});
