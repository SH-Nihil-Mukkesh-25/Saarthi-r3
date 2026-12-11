"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// History (Maga's alerts history, Saarthi's look): every family event, by day, with filters and
// "Show older" paging. Only the derived events the phone sends; no messages, no screens.
import { useCallback, useEffect, useState } from "react";
import { Card, ErrorNote, Loading, PageTitle, clockOf, dateOf } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { api, familyPath } from "@/lib/api";
import { HISTORY_FILTERS, byDay, type HistoryFilter } from "@/lib/history";
import type { FamilyEvent, Parent } from "@/lib/types";
import { useCaregiverLang } from "@/lib/use-memory";
import { eventWords, historyWords, type HistoryWords } from "@/lib/words";

const PAGE = 50;
const TONE = { high: "border-l-bad", warn: "border-l-warn", info: "border-l-line" };

function useHistory(parent: Parent) {
  const [events, setEvents] = useState<FamilyEvent[] | null>(null);
  const [more, setMore] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const load = useCallback(
    async (before?: string) => {
      const q = `?limit=${PAGE}${before ? `&before=${encodeURIComponent(before)}` : ""}`;
      try {
        const { events: page } = await api<{ events: FamilyEvent[] }>(parent, familyPath(parent, "events", q));
        setEvents((old) => [...(old ?? []), ...page]);
        setMore(page.length === PAGE);
      } catch (e) {
        setError((e as Error).message);
      }
    },
    [parent],
  );
  // The first page loads once per parent; the page is keyed by parent, so state starts empty.
  // eslint-disable-next-line react-hooks/set-state-in-effect
  useEffect(() => void load(), [load]);
  const older = () => events?.length && load(events[events.length - 1].ts);
  return { events, more, error, older };
}

function Filters({ value, onPick, words }: { value: HistoryFilter; onPick: (f: HistoryFilter) => void; words: HistoryWords }) {
  return (
    <div role="radiogroup" aria-label={words.filterLabel} className="mb-4 flex flex-wrap gap-2">
      {HISTORY_FILTERS.map((f) => (
        <button key={f} type="button" role="radio" aria-checked={value === f} onClick={() => onPick(f)}
          className={`rounded-full px-4 py-1.5 text-sm ${value === f ? "bg-terracotta text-white" : "bg-peach text-brown hover:bg-peach-deep"}`}>
          {words.filters[f]}
        </button>
      ))}
    </div>
  );
}

function History({ parent }: { parent: Parent }) {
  const words = historyWords(useCaregiverLang(parent));
  const { events, more, error, older } = useHistory(parent);
  const [filter, setFilter] = useState<HistoryFilter>("all");
  const days = byDay(events ?? [], filter);
  return (
    <>
      <PageTitle title={words.title} sub={words.sub(parent.elderName)} />
      <Filters value={filter} onPick={setFilter} words={words} />
      {error && <ErrorNote message={error} />}
      {!events && !error && <Loading />}
      {events && days.length === 0 && <Card><p className="text-muted">{words.empty(parent.elderName)}</p></Card>}
      <div className="space-y-4">
        {days.map((d) => (
          <Card key={d.day}>
            <h2 className="font-display text-xl text-brown">{dateOf(d.events[0].ts)}</h2>
            <ul className="mt-3 divide-y divide-line">
              {d.events.map((e) => (
                <li key={e.id} className={`flex gap-4 border-l-4 py-2.5 pl-3 ${TONE[e.severity] ?? TONE.info}`}>
                  <span className="tnum w-20 shrink-0 text-sm text-muted">{clockOf(e.ts)}</span>
                  <span>{eventWords(e)}</span>
                </li>
              ))}
            </ul>
          </Card>
        ))}
      </div>
      {events && events.length > 0 && (
        more ? (
          <button type="button" onClick={() => void older()} className="mt-4 rounded-full border border-line bg-card px-5 py-2.5 text-brown hover:bg-peach">
            {words.older}
          </button>
        ) : (
          <p className="mt-4 text-sm text-muted">{words.noMore}</p>
        )
      )}
    </>
  );
}

export default function HistoryPage() {
  return <ForParent>{(p) => <History parent={p} />}</ForParent>;
}
