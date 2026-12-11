import { describe, expect, it } from "vitest";
import { upstreamQuery, upstreamTarget } from "./proxy";

describe("proxy allowlist", () => {
  it("allows the caregiver routes of one household", () => {
    expect(upstreamTarget(["family", "fam_0123456789ab", "day"], "GET")).toBe("/v1/family/fam_0123456789ab/day");
    expect(upstreamTarget(["family", "fam_0123456789ab", "remind-now"], "POST")).toBe(
      "/v1/family/fam_0123456789ab/remind-now",
    );
    expect(upstreamTarget(["family", "pair", "claim"], "POST")).toBe("/v1/family/pair/claim");
    expect(upstreamTarget(["family", "fam_0123456789ab", "medicine"], "POST")).toBe(
      "/v1/family/fam_0123456789ab/medicine",
    );
    expect(upstreamTarget(["family", "fam_0123456789ab", "medicine"], "GET")).toBeNull();
    // E19: the family reads the phone's setup ticks; only the phone may write them.
    expect(upstreamTarget(["family", "fam_0123456789ab", "setup"], "GET")).toBe("/v1/family/fam_0123456789ab/setup");
    expect(upstreamTarget(["family", "fam_0123456789ab", "setup"], "POST")).toBeNull();
    expect(upstreamTarget(["family", "phone", "setup"], "POST")).toBeNull();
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
    // M2 /history pages back with before=<ts>; anything that is not a timestamp is dropped.
    expect(upstreamQuery(new URLSearchParams("before=2026-12-10T08:00:00Z"))).toBe("?before=2026-12-10T08%3A00%3A00Z");
    expect(upstreamQuery(new URLSearchParams("before=<script>"))).toBe("");
  });

  it("allows the memory routes and nothing else under memory", () => {
    const fam = "fam_0123456789ab";
    expect(upstreamTarget(["family", fam, "memory"], "GET")).toBe(`/v1/family/${fam}/memory`);
    expect(upstreamTarget(["family", fam, "memory", "graph"], "GET")).toBe(`/v1/family/${fam}/memory/graph`);
    expect(upstreamTarget(["family", fam, "context-traces"], "GET")).toBe(`/v1/family/${fam}/context-traces`);
    expect(upstreamTarget(["family", fam, "memory", "personal:12"], "DELETE")).toBe(
      `/v1/family/${fam}/memory/personal:12`,
    );
    expect(upstreamTarget(["family", fam, "memory", "personal:12"], "GET")).toBeNull();
    expect(upstreamTarget(["family", fam, "memory", "..%2f"], "DELETE")).toBeNull();
    expect(upstreamTarget(["family", fam, "memory", "graph"], "DELETE")).toBeNull();
    expect(upstreamTarget(["family", fam, "day"], "DELETE")).toBeNull();
    expect(upstreamTarget(["family", "phone", "memory", "sync"], "POST")).toBeNull();
  });

  it("allows the lesson pack routes and nothing else under experts", () => {
    const fam = "fam_0123456789ab";
    const base = `/v1/family/${fam}/experts`;
    expect(upstreamTarget(["family", fam, "experts"], "GET")).toBe(base);
    expect(upstreamTarget(["family", fam, "experts", "youtube"], "GET")).toBe(`${base}/youtube`);
    expect(upstreamTarget(["family", fam, "experts", "youtube"], "PUT")).toBe(`${base}/youtube`);
    expect(upstreamTarget(["family", fam, "experts", "draft"], "POST")).toBe(`${base}/draft`);
    expect(upstreamTarget(["family", fam, "experts", "youtube"], "POST")).toBeNull();
    expect(upstreamTarget(["family", fam, "experts", "youtube"], "DELETE")).toBeNull();
    expect(upstreamTarget(["family", fam, "experts", "..%2f"], "GET")).toBeNull();
    expect(upstreamTarget(["family", fam, "experts", "Youtube"], "PUT")).toBeNull();
    expect(upstreamTarget(["family", fam, "experts"], "PUT")).toBeNull();
    expect(upstreamTarget(["family", fam, "day"], "PUT")).toBeNull();
    expect(upstreamTarget(["family", "phone", "experts"], "GET")).toBeNull();
  });

  it("passes the memory filters", () => {
    expect(upstreamQuery(new URLSearchParams("kind=medication&q=sugar"))).toBe("?kind=medication&q=sugar");
    expect(upstreamQuery(new URLSearchParams("kind=turn"))).toBe("");
    expect(upstreamQuery(new URLSearchParams("q=a%0Ab"))).toBe("");
  });
});
