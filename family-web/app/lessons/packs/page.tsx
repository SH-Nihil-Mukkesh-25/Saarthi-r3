"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Lesson packs (Maga's expert catalog, detail and maker on one page): turn packs on per parent,
// see what each teaches and refuses, and draft a new one for the Saarthi team.
import { useEffect, useState } from "react";
import { ErrorNote, Loading, PageTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { PackMaker } from "@/components/packs/maker";
import { PackRow } from "@/components/packs/pack-row";
import { api, familyPath } from "@/lib/api";
import type { PackSummary } from "@/lib/packs";
import type { Parent, Skill } from "@/lib/types";
import { useCaregiverLang } from "@/lib/use-memory";
import { packWords } from "@/lib/words";

type Loaded = { packs: PackSummary[]; skills: Skill[] };

function Packs({ parent }: { parent: Parent }) {
  const lang = useCaregiverLang(parent);
  const words = packWords(lang);
  const [data, setData] = useState<Loaded | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const ctl = new AbortController();
    const q = lang ? `?lang=${lang}` : "";
    Promise.all([
      api<{ experts: PackSummary[] }>(parent, familyPath(parent, "experts"), { signal: ctl.signal }),
      api<{ skills: Skill[] }>(parent, familyPath(parent, "skills", q), { signal: ctl.signal }),
    ])
      .then(([p, s]) => setData({ packs: p.experts, skills: s.skills }))
      .catch((e: unknown) => {
        if (!ctl.signal.aborted) setError(e instanceof Error ? e.message : "Something went wrong.");
      });
    return () => ctl.abort();
  }, [parent, lang]);

  return (
    <>
      <PageTitle title={words.title} sub={words.intro(parent.elderName)} />
      {error && <ErrorNote message={error} />}
      {!data && !error && <Loading />}
      {data && (
        <div className="space-y-4">
          {data.packs.length === 0 && <p className="text-muted">{words.empty}</p>}
          {data.packs.map((p) => <PackRow key={p.name} parent={parent} pack={p} lang={lang} words={words} />)}
          <PackMaker parent={parent} skills={data.skills} words={words} />
        </div>
      )}
    </>
  );
}

export default function PacksPage() {
  return <ForParent>{(parent) => <Packs parent={parent} />}</ForParent>;
}
