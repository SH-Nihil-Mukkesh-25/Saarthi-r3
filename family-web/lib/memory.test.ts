import { describe, expect, it } from "vitest";
import { factLine, graphLinks, groupFacts, kindOf, medianRead, signalCounts, type Fact, type Graph, type Trace } from "./memory";

const fact = (id: string, kind: string, ts: number): Fact => ({ id, kind, text: id, ts, source: "x", scope: "personal" });

describe("memory helpers", () => {
  it("folds kind aliases", () => {
    expect(kindOf("medicines")).toBe("medication");
    expect(kindOf("dose_event")).toBe("medication");
    expect(kindOf("preference")).toBe("preference");
  });

  it("groups facts by kind in a fixed order, newest first", () => {
    const g = groupFacts([fact("a", "medication", 1), fact("b", "person", 2), fact("c", "medication", 3), fact("d", "preference", 4)]);
    expect(g.map((x) => x.kind)).toEqual(["person", "medication", "preference"]);
    expect(g[1].facts.map((f) => f.id)).toEqual(["c", "a"]);
  });

  it("reads the median tokens and counts signals", () => {
    const t = (used: number, whys: string[]): Trace => ({
      id: used, ts: 0, query: "q", intent: "general", budget: 800, used_tokens: used, latency_ms: 1,
      items: whys.map((why, i) => ({ id: `${i}`, kind: "fact", text: "", score: 1, scope: "personal", why })),
      skipped: 0, known_facts: 0, known_tokens: 0,
    });
    expect(medianRead([t(30, []), t(10, []), t(20, [])])).toBe(20);
    expect(medianRead([])).toBe(0);
    expect(signalCounts([t(1, ["bm25", "graph"]), t(1, ["graph"])])).toEqual([["graph", 2], ["bm25", 1]]);
  });

  it("keeps one link per pair and drops unknown nodes", () => {
    const g = {
      center: "me",
      nodes: [{ id: "me" }, { id: "n:ravi" }],
      edges: [
        { src: "me", dst: "n:ravi", rel: "son" },
        { src: "n:ravi", dst: "me", rel: "son" },
        { src: "me", dst: "n:ghost", rel: "x" },
        { src: "me", dst: "me", rel: "x" },
      ],
    } as unknown as Graph;
    expect(graphLinks(g)).toEqual([{ source: "me", target: "n:ravi", rel: "son" }]);
  });

  it("drops the kind and name labels from a fact line", () => {
    expect(factLine("Routine - name: Morning walk; schedule: 06:30")).toBe("Morning walk; schedule: 06:30");
    expect(factLine("Ravi is her son")).toBe("Ravi is her son");
  });
});
