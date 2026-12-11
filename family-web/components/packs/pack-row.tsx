"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// One lesson pack: its title and goal, an on/off switch, and what is inside on request.
import { useState } from "react";
import { Card, ErrorNote, Loading } from "@/components/bits";
import { api, familyPath } from "@/lib/api";
import { inLang, lessonsAndTips, type PackDetail, type PackSummary } from "@/lib/packs";
import type { Parent } from "@/lib/types";
import type { PackWords } from "@/lib/words";

type Props = { parent: Parent; pack: PackSummary; lang: string | null; words: PackWords };

function Inside({ detail, lang, words }: { detail: PackDetail; lang: string | null; words: PackWords }) {
  const { lessons, tips } = lessonsAndTips(detail.skills);
  return (
    <div className="mt-4 space-y-3 text-charcoal">
      <p className="font-semibold text-brown">{words.lessons}</p>
      <ul className="list-disc pl-6">{lessons.map((s) => <li key={s.id}>{inLang(s.title, lang)}</li>)}</ul>
      {tips.length > 0 && (
        <>
          <p className="font-semibold text-brown">{words.tips}</p>
          <ul className="list-disc pl-6">{tips.map((s) => <li key={s.id}>{inLang(s.title, lang)}</li>)}</ul>
        </>
      )}
      <p className="font-semibold text-brown">{words.never}</p>
      <ul className="list-disc pl-6">{detail.never.map((n) => <li key={n.rule}>{n.rule}</li>)}</ul>
    </div>
  );
}

export function PackRow({ parent, pack, lang, words }: Props) {
  const [enabled, setEnabled] = useState(pack.enabled);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [detail, setDetail] = useState<PackDetail | "loading" | null>(null);
  const path = familyPath(parent, `experts/${encodeURIComponent(pack.name)}`);

  const toggle = async () => {
    setBusy(true);
    setError(null);
    try {
      const out = await api<{ enabled: boolean }>(parent, path, { method: "PUT", body: { enabled: !enabled } });
      setEnabled(out.enabled);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Something went wrong.");
    } finally {
      setBusy(false);
    }
  };
  const open = async () => {
    if (detail) return setDetail(null);
    setDetail("loading");
    try {
      setDetail(await api<PackDetail>(parent, path));
    } catch (e) {
      setDetail(null);
      setError(e instanceof Error ? e.message : "Something went wrong.");
    }
  };

  return (
    <Card>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="font-display text-2xl text-brown">{inLang(pack.title, lang)}</h2>
          <p className="mt-1 text-charcoal">{pack.goal}</p>
          <p className="mt-1 text-sm text-muted">{enabled ? words.on : words.off} · {words.uses(pack.uses)}</p>
        </div>
        <button
          type="button"
          onClick={toggle}
          disabled={busy}
          aria-pressed={enabled}
          className="rounded-2xl border border-line px-4 py-2 text-brown hover:bg-peach/60 disabled:opacity-50"
        >
          {enabled ? words.turnOff : words.turnOn}
        </button>
      </div>
      <button type="button" onClick={open} aria-expanded={detail !== null} className="mt-3 text-sm text-brown underline">
        {detail ? words.less : words.more}
      </button>
      {detail === "loading" && <Loading />}
      {detail && detail !== "loading" && <Inside detail={detail} lang={lang} words={words} />}
      {error && <div className="mt-3"><ErrorNote message={error} /></div>}
    </Card>
  );
}
