"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// The memory graph canvas (react-force-graph-2d), on Saarthi's palette. Loaded with next/dynamic,
// ssr:false: it needs window. Each kind of node pulls toward its own angle so kinds read as clusters.
import { useEffect, useMemo, useRef, useState } from "react";
import ForceGraph2D, { type ForceGraphMethods, type LinkObject, type NodeObject } from "react-force-graph-2d";
import { graphLinks, KIND_COLORS, KIND_ORDER, kindOf, type GNode, type Graph } from "@/lib/memory";

type N = NodeObject<GNode>;
type L = LinkObject<GNode, { rel: string }>;

const CENTER_COLOR = "#b95a35";
const INK = "#2b2724";
const MUTED = "#75655a";
const LINE = "#ecc9ad";
const CLUSTER_RADIUS = 170;
const LABEL_ROOM = 56;

const radius = (n: GNode, center: string) => (n.id === center ? 10 : 4 + Math.min(6, Math.sqrt(n.facts.length) * 1.7));

function clusterForce(nodes: N[], center: string) {
  return (alpha: number) => {
    for (const n of nodes) {
      if (n.id === center) continue;
      const a = (Math.max(0, KIND_ORDER.indexOf(kindOf(n.kind))) / KIND_ORDER.length) * 2 * Math.PI;
      n.vx = (n.vx ?? 0) + (Math.cos(a) * CLUSTER_RADIUS - (n.x ?? 0)) * 0.05 * alpha;
      n.vy = (n.vy ?? 0) + (Math.sin(a) * CLUSTER_RADIUS - (n.y ?? 0)) * 0.05 * alpha;
    }
  };
}

/** Pushes overlapping nodes apart, leaving room for the label. O(n^2): fine for one person's few dozen nodes. */
function collideForce(nodes: N[], center: string) {
  return () => {
    for (let i = 0; i < nodes.length; i++) {
      for (let j = i + 1; j < nodes.length; j++) {
        const a = nodes[i];
        const b = nodes[j];
        const dx = (b.x ?? 0) - (a.x ?? 0);
        const dy = (b.y ?? 0) - (a.y ?? 0);
        const d = Math.hypot(dx, dy) || 1;
        const min = radius(a, center) + radius(b, center) + LABEL_ROOM;
        if (d >= min) continue;
        const k = ((min - d) / d) * 0.5;
        a.vx = (a.vx ?? 0) - dx * k;
        a.vy = (a.vy ?? 0) - dy * k;
        b.vx = (b.vx ?? 0) + dx * k;
        b.vy = (b.vy ?? 0) + dy * k;
      }
    }
  };
}

type Strength = { strength: (v: number) => void };
type Distance = { distance: (v: number) => void };

function drawNode(n: N, ctx: CanvasRenderingContext2D, scale: number, center: string, font: string) {
  const isCenter = n.id === center;
  const r = radius(n, center);
  const x = n.x ?? 0;
  const y = n.y ?? 0;
  ctx.beginPath();
  ctx.arc(x, y, r, 0, 2 * Math.PI);
  ctx.fillStyle = isCenter ? CENTER_COLOR : KIND_COLORS[kindOf(n.kind)] ?? MUTED;
  ctx.fill();
  if (isCenter) {
    ctx.beginPath();
    ctx.arc(x, y, r * 0.42, 0, 2 * Math.PI);
    ctx.fillStyle = "#fffdf9";
    ctx.fill();
  }
  ctx.font = `${isCenter ? 600 : 500} ${(isCenter ? 13 : 11) / Math.max(scale, 0.6)}px ${font}`;
  ctx.textAlign = "center";
  ctx.textBaseline = "top";
  ctx.fillStyle = INK;
  ctx.fillText(n.label, x, y + r + 4);
}

export default function GraphCanvas({
  g,
  centerLabel,
  onPick,
  height = 480,
}: {
  g: Graph;
  centerLabel: string;
  onPick: (n: GNode) => void;
  height?: number;
}) {
  const wrap = useRef<HTMLDivElement>(null);
  const fg = useRef<ForceGraphMethods<N, L> | undefined>(undefined);
  const [w, setW] = useState(0);
  const font = useMemo(() => getComputedStyle(document.body).fontFamily, []);
  const data = useMemo(
    () => ({
      // the engine names her by install id; the family knows her by name
      nodes: g.nodes.map((n) => (n.id === g.center ? { ...n, label: centerLabel, fx: 0, fy: 0 } : { ...n })) as N[],
      links: graphLinks(g) as L[],
    }),
    [g, centerLabel],
  );

  useEffect(() => {
    const ro = new ResizeObserver(([e]) => setW(e.contentRect.width));
    if (wrap.current) ro.observe(wrap.current);
    return () => ro.disconnect();
  }, []);
  useEffect(() => {
    const f = fg.current;
    if (!f) return;
    f.d3Force("cluster", clusterForce(data.nodes, g.center) as never);
    f.d3Force("collide", collideForce(data.nodes, g.center) as never);
    (f.d3Force("charge") as unknown as Strength | undefined)?.strength(-240);
    (f.d3Force("link") as unknown as Distance | undefined)?.distance(105);
    f.d3ReheatSimulation();
  }, [data, g.center, w]);

  return (
    <div ref={wrap} className="w-full" style={{ height }}>
      {w > 0 && (
        <ForceGraph2D<GNode, { rel: string }>
          ref={fg}
          width={w}
          height={height}
          graphData={data}
          cooldownTicks={120}
          cooldownTime={4000}
          onEngineStop={() => fg.current?.zoomToFit(400, 56)}
          nodeLabel={(n) => `${n.label}: ${n.facts.length}`}
          onNodeClick={(n) => onPick(n)}
          nodeCanvasObject={(n, ctx, scale) => drawNode(n, ctx, scale, g.center, font)}
          nodePointerAreaPaint={(n, color, ctx) => {
            ctx.fillStyle = color;
            ctx.beginPath();
            ctx.arc(n.x ?? 0, n.y ?? 0, radius(n, g.center) + 4, 0, 2 * Math.PI);
            ctx.fill();
          }}
          linkColor={() => LINE}
          linkWidth={1.2}
        />
      )}
    </div>
  );
}
