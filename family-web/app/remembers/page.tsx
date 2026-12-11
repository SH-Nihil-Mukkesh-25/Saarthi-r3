"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Everything Saarthi keeps that the parent shared, by kind, with a Hide button per fact; and, when
// there are replies to show, which facts Saarthi read for each (Maga's "How Maga remembers").
import { useState } from "react";
import { Card, PageTitle, SectionTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { EmptyNote, MemoryGate } from "@/components/memory/states";
import { api, familyPath } from "@/lib/api";
import { factLine, groupFacts, medianRead, signalCounts, type Fact, type Trace } from "@/lib/memory";
import type { Parent } from "@/lib/types";
import { useMemoryRoute, useMemoryWords } from "@/lib/use-memory";
import type { MemoryWords } from "@/lib/words";

function FactRow({ parent, fact, words }: { parent: Parent; fact: Fact; words: MemoryWords }) {
  const [hidden, setHidden] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const hide = async () => {
    setBusy(true);
    setError(null);
    try {
      await api(parent, familyPath(parent, `memory/${encodeURIComponent(fact.id)}`), { method: "DELETE" });
      setHidden(true);
    } catch (e) {
      setError(e instanceof Error ? e.message : words.unreachable);
    } finally {
      setBusy(false);
    }
  };
  if (hidden) return <li className="text-muted italic">{words.hidden}</li>;
  return (
    <li className="flex items-start justify-between gap-3">
      <span className="text-charcoal">{factLine(fact.text)}</span>
      <span className="flex shrink-0 flex-col items-end">
        <button
          type="button"
          onClick={hide}
          disabled={busy}
          className="rounded-2xl border border-line px-3 py-1 text-sm text-brown hover:bg-peach/60 disabled:opacity-50"
        >
          {words.hide}
        </button>
        {error && <span role="alert" className="mt-1 text-sm text-bad">{error}</span>}
      </span>
    </li>
  );
}

function Facts({ parent, words }: { parent: Parent; words: MemoryWords }) {
  const { state } = useMemoryRoute<{ facts: Fact[] }>(parent, "memory?limit=200");
  return (
    <MemoryGate state={state} words={words} name={parent.elderName}>
      {({ facts }) =>
        facts.length === 0 ? (
          <EmptyNote text={words.empty(parent.elderName)} />
        ) : (
          <div className="space-y-4">
            {groupFacts(facts).map((g) => (
              <Card key={g.kind}>
                <SectionTitle>{words.kinds[g.kind] ?? g.kind}</SectionTitle>
                <ul className="mt-3 space-y-3">
                  {g.facts.map((f) => <FactRow key={f.id} parent={parent} fact={f} words={words} />)}
                </ul>
              </Card>
            ))}
          </div>
        )
      }
    </MemoryGate>
  );
}

function TraceList({ traces, words, name }: { traces: Trace[]; words: MemoryWords; name: string }) {
  const known = traces.find((t) => t.known_tokens)?.known_tokens ?? 0;
  const signals = signalCounts(traces);
  return (
    <div className="space-y-4">
      <Card>
        <p className="font-display text-2xl text-brown">{words.reads(medianRead(traces), known, name)}</p>
        {signals.length > 0 && (
          <p className="mt-3 text-muted">
            {words.howFound}: {signals.map(([w, n]) => `${words.why[w] ?? w} ${n}`).join(", ")}
          </p>
        )}
      </Card>
      <SectionTitle>{words.latest}</SectionTitle>
      <ul className="space-y-3">
        {traces.map((t) => (
          <li key={t.id}>
            <Card>
              <p className="font-display text-xl text-brown">&ldquo;{t.query}&rdquo;</p>
              <ul className="mt-2 space-y-1 text-charcoal">
                {t.items.map((it) => (
                  <li key={it.id}>{it.text} <span className="text-sm text-muted">({words.why[it.why] ?? it.why})</span></li>
                ))}
              </ul>
            </Card>
          </li>
        ))}
      </ul>
    </div>
  );
}

function Traces({ parent, words }: { parent: Parent; words: MemoryWords }) {
  const { state } = useMemoryRoute<{ traces: Trace[] }>(parent, "context-traces?limit=20");
  if (state.status !== "ok") return null; // the facts section already explains loading, off and errors
  return (
    <section className="mt-10">
      <h2 className="font-display text-3xl text-brown">{words.xrayTitle}</h2>
      <p className="mb-4 mt-2 text-lg text-muted">{words.xraySub(parent.elderName)}</p>
      {state.data.traces.length === 0 ? (
        <EmptyNote text={words.xrayEmpty(parent.elderName)} />
      ) : (
        <TraceList traces={state.data.traces} words={words} name={parent.elderName} />
      )}
    </section>
  );
}

function Remembers({ parent }: { parent: Parent }) {
  const words = useMemoryWords(parent);
  return (
    <>
      <PageTitle title={words.remembersTitle} sub={words.remembersSub(parent.elderName)} />
      <Facts parent={parent} words={words} />
      <Traces parent={parent} words={words} />
    </>
  );
}

export default function RemembersPage() {
  return <ForParent>{(p) => <Remembers parent={p} />}</ForParent>;
}
