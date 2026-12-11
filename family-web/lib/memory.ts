// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Shapes and helpers for the Memory pages (Maga's web/app/memory/kinds.ts and lib/maga.tsx), on
// Saarthi's palette. Data comes from GET /v1/family/{id}/memory, /memory/graph, /context-traces,
// which answer only while the parent has turned on memory sharing on their phone.

export type GFact = { id: string; text: string; kind: string; ts?: number | null; scope?: string };
export type GNode = {
  id: string;
  label: string;
  kind: string;
  scope: "personal" | "household";
  facts: GFact[];
};
export type Graph = {
  nodes: GNode[];
  edges: { src: string; dst: string; rel: string }[];
  center: string;
  fact_nodes: Record<string, string[]>;
  stats: {
    facts: number;
    tokens: number;
    by_kind: Record<string, number>;
    household: number;
    personal: number;
    growth: { day: string; n: number }[];
  };
};
export type Fact = { id: string; kind: string; text: string; ts: number | null; source: string; scope: string };
export type TraceItem = { id: string; kind: string; text: string; score: number; scope: string; why: string };
export type Trace = {
  id: number;
  ts: number;
  query: string;
  intent: string;
  budget: number;
  used_tokens: number;
  latency_ms: number;
  items: TraceItem[];
  skipped: number;
  known_facts: number;
  known_tokens: number;
};

/** Cluster colours by node kind, from Saarthi's tokens (app/globals.css). */
export const KIND_COLORS: Record<string, string> = {
  person: "#b95a35", // terracotta
  medication: "#5f8358", // sage
  place: "#a8701c", // warn amber
  doctor: "#94462a", // terracotta deep
  condition: "#a3361f", // bad red
  routine: "#5a3a24", // brown
};
export const KIND_ORDER = Object.keys(KIND_COLORS);

const ALIAS: Record<string, string> = {
  people: "person", contact: "person", relation: "person", medicine: "medication",
  medicines: "medication", medications: "medication", dose_event: "medication",
  places: "place", doctors: "doctor", conditions: "condition", routines: "routine", habit: "routine",
};
export const kindOf = (k: string): string => ALIAS[k] ?? k;

/** A stored fact as a family member reads it: "Routine - name: Morning walk; schedule: 06:30"
 * becomes "Morning walk; schedule: 06:30" (the page already groups by kind). */
export function factLine(text: string): string {
  return text.replace(/^[A-Z][a-z]+ - /, "").replace(/^name: /, "");
}

/** Facts grouped by kind for the Remembers page, kinds in a fixed order, newest first inside. */
export function groupFacts(facts: readonly Fact[]): { kind: string; facts: Fact[] }[] {
  const groups = new Map<string, Fact[]>();
  for (const f of facts) {
    const k = kindOf(f.kind);
    groups.set(k, [...(groups.get(k) ?? []), f]);
  }
  const rank = (k: string) => (KIND_ORDER.includes(k) ? KIND_ORDER.indexOf(k) : KIND_ORDER.length);
  return [...groups.entries()]
    .sort(([a], [b]) => rank(a) - rank(b) || a.localeCompare(b))
    .map(([kind, list]) => ({ kind, facts: [...list].sort((x, y) => (y.ts ?? 0) - (x.ts ?? 0)) }));
}

/** Median of the tokens Saarthi read per question (Maga's "reads N of M" line). */
export function medianRead(traces: readonly Trace[]): number {
  const s = traces.map((t) => t.used_tokens).sort((a, b) => a - b);
  return s.length ? s[Math.floor(s.length / 2)] : 0;
}

/** How each fact was found, counted over traces, most used first. */
export function signalCounts(traces: readonly Trace[]): [string, number][] {
  const out: Record<string, number> = {};
  for (const it of traces.flatMap((t) => t.items)) out[it.why] = (out[it.why] ?? 0) + 1;
  return Object.entries(out).sort((a, b) => b[1] - a[1]);
}

/** Graph edges for the canvas: one link per pair, none to unknown nodes or to itself. */
export function graphLinks(g: Graph): { source: string; target: string; rel: string }[] {
  const ids = new Set(g.nodes.map((n) => n.id));
  const seen = new Set<string>();
  return g.edges.flatMap((e) => {
    const [s, t] = e.dst === g.center ? [e.dst, e.src] : [e.src, e.dst];
    const key = [s, t].sort().join("|");
    if (s === t || seen.has(key) || !ids.has(s) || !ids.has(t)) return [];
    seen.add(key);
    return [{ source: s, target: t, rel: e.rel }];
  });
}
