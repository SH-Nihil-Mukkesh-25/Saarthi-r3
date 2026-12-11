import { describe, expect, it } from "vitest";
import { byDay, istDay, matches } from "./history";
import type { FamilyEvent } from "./types";

const ev = (id: string, ts: string, kind: string): FamilyEvent => ({ id, ts, kind, severity: "info", summary_key: "x.y", params: {} });

describe("history", () => {
  it("uses India time for the day", () => {
    expect(istDay("2026-12-10T20:00:00Z")).toBe("2026-12-11");
  });

  it("groups newest day first and drops duplicates", () => {
    const list = [
      ev("a", "2026-12-10T03:00:00Z", "dose_taken"),
      ev("b", "2026-12-11T03:00:00Z", "scam_high"),
      ev("c", "2026-12-11T05:00:00Z", "task_done"),
      ev("c", "2026-12-11T05:00:00Z", "task_done"),
    ];
    expect(byDay(list, "all")).toEqual([
      { day: "2026-12-11", events: [list[2], list[1]] },
      { day: "2026-12-10", events: [list[0]] },
    ]);
  });

  it("filters by kind group", () => {
    expect(matches(ev("a", "2026-12-10T03:00:00Z", "missed_dose"), "medicine")).toBe(true);
    expect(matches(ev("a", "2026-12-10T03:00:00Z", "red_flag"), "safety")).toBe(true);
    expect(matches(ev("a", "2026-12-10T03:00:00Z", "skill_learned"), "safety")).toBe(false);
    expect(matches(ev("a", "2026-12-10T03:00:00Z", "consent_changed"), "all")).toBe(true);
    expect(byDay([ev("a", "2026-12-10T03:00:00Z", "pairing_connected")], "lessons")).toEqual([]);
  });
});
