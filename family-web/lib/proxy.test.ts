import { describe, expect, it } from "vitest";
import { upstreamQuery, upstreamTarget } from "./proxy";

describe("proxy allowlist", () => {
  it("allows the caregiver routes of one household", () => {
    expect(upstreamTarget(["family", "fam_0123456789ab", "day"], "GET")).toBe("/v1/family/fam_0123456789ab/day");
    expect(upstreamTarget(["family", "fam_0123456789ab", "remind-now"], "POST")).toBe(
      "/v1/family/fam_0123456789ab/remind-now",
    );
    expect(upstreamTarget(["family", "pair", "claim"], "POST")).toBe("/v1/family/pair/claim");
  });

  it("refuses phone-only, admin and unknown routes", () => {
    for (const path of [
      ["family", "pair", "create"],
      ["family", "pair", "revoke"],
      ["family", "pair", "members"],
      ["family", "poke", "poll"],
      ["family", "reminders", "outcome"],
      ["devices", "register"],
      ["nav", "admin-ui"],
      ["family", "fam_0123456789ab", "secret"],
    ]) {
      expect(upstreamTarget(path, "POST")).toBeNull();
      expect(upstreamTarget(path, "GET")).toBeNull();
    }
  });

  it("refuses the wrong method", () => {
    expect(upstreamTarget(["family", "fam_0123456789ab", "day"], "POST")).toBeNull();
    expect(upstreamTarget(["family", "pair", "claim"], "GET")).toBeNull();
  });

  it("refuses traversal and odd ids", () => {
    expect(upstreamTarget(["family", "..", "day"], "GET")).toBeNull();
    expect(upstreamTarget(["family", "fam_0123456789ab/../x", "day"], "GET")).toBeNull();
    expect(upstreamTarget(["family", "%2e%2e", "day"], "GET")).toBeNull();
    expect(upstreamTarget(["family", "pair", "day"], "GET")).toBeNull();
  });

  it("passes only known query parameters", () => {
    const q = upstreamQuery(new URLSearchParams("lang=ta&limit=20&token=cg_x&since=2026-12-11T00:00:00Z"));
    expect(q).toBe("?lang=ta&limit=20&since=2026-12-11T00%3A00%3A00Z");
    expect(upstreamQuery(new URLSearchParams("lang=fr"))).toBe("");
  });
});
