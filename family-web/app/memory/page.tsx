"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Memory: what Saarthi remembers about the parent, as a graph, while they share it.
import dynamic from "next/dynamic";
import { useState } from "react";
import { Card, Loading, PageTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { EmptyNote, MemoryGate } from "@/components/memory/states";
import { factLine, KIND_COLORS, KIND_ORDER, kindOf, type GNode, type Graph } from "@/lib/memory";
import type { Parent } from "@/lib/types";
import { useMemoryRoute, useMemoryWords } from "@/lib/use-memory";
import type { MemoryWords } from "@/lib/words";

const GraphCanvas = dynamic(() => import("@/components/memory/graph-canvas"), { ssr: false, loading: () => <Loading /> });

function Legend({ words }: { words: MemoryWords }) {
  return (
    <ul className="flex flex-wrap gap-x-4 gap-y-1 text-sm text-muted">
      {KIND_ORDER.map((k) => (
        <li key={k} className="flex items-center gap-1.5">
          <span aria-hidden className="inline-block h-3 w-3 rounded-full" style={{ background: KIND_COLORS[k] }} />
          {words.kinds[k] ?? k}
        </li>
      ))}
    </ul>
  );
}

/** The same nodes as buttons: the canvas cannot be reached by keyboard or a screen reader. */
function NodeButtons({ g, picked, onPick }: { g: Graph; picked: GNode | null; onPick: (n: GNode) => void }) {
  return (
    <ul className="flex flex-wrap gap-2">
      {g.nodes
        .filter((n) => n.id !== g.center)
        .map((n) => (
          <li key={n.id}>
            <button
              type="button"
              aria-pressed={picked?.id === n.id}
              onClick={() => onPick(n)}
              className="flex items-center gap-1.5 rounded-2xl border border-line px-3 py-1 text-sm text-brown hover:bg-peach/60 aria-pressed:bg-peach"
            >
              <span aria-hidden className="inline-block h-2.5 w-2.5 rounded-full" style={{ background: KIND_COLORS[kindOf(n.kind)] }} />
              {n.label}
            </button>
          </li>
        ))}
    </ul>
  );
}

function Picked({ node, words }: { node: GNode; words: MemoryWords }) {
  const label = words.kinds[kindOf(node.kind)] ?? node.kind;
  return (
    <Card>
      <p className="text-sm font-medium uppercase tracking-wider text-terracotta-deep">{label}</p>
      <h2 className="mt-1 font-display text-2xl text-brown">{node.label}</h2>
      <ul className="mt-3 space-y-2">
        {node.facts.map((f) => (
          <li key={f.id} className="text-charcoal">{factLine(f.text)}</li>
        ))}
      </ul>
    </Card>
  );
}

function MemoryGraph({ parent }: { parent: Parent }) {
  const words = useMemoryWords(parent);
  const { state } = useMemoryRoute<Graph>(parent, "memory/graph");
  const [picked, setPicked] = useState<GNode | null>(null);
  return (
    <>
      <PageTitle title={words.memoryTitle} sub={words.memorySub(parent.elderName)} />
      <MemoryGate state={state} words={words} name={parent.elderName}>
        {(g) =>
          g.nodes.length <= 1 ? (
            <EmptyNote text={words.empty(parent.elderName)} />
          ) : (
            <div className="space-y-4">
              <Card className="p-3 sm:p-4">
                <GraphCanvas g={g} centerLabel={parent.elderName} onPick={(n) => setPicked(n.id === g.center ? { ...n, label: parent.elderName } : n)} />
              </Card>
              <Legend words={words} />
              <NodeButtons g={g} picked={picked} onPick={setPicked} />
              {picked ? <Picked node={picked} words={words} /> : <p className="text-muted">{words.graphHint}</p>}
            </div>
          )
        }
      </MemoryGate>
    </>
  );
}

export default function MemoryPage() {
  return <ForParent>{(p) => <MemoryGraph parent={p} />}</ForParent>;
}
