"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// The pack maker (Maga's Expert Maker): the family describes a pack, the server returns a draft.
// Nothing is stored or sent to the phone; a person on the Saarthi team publishes it.
import { useState, type FormEvent } from "react";
import { Card, ErrorNote, SectionTitle } from "@/components/bits";
import { api, familyPath } from "@/lib/api";
import { ruleLines, type Draft } from "@/lib/packs";
import type { Parent, Skill } from "@/lib/types";
import type { PackWords } from "@/lib/words";

const FIELD = "mt-1 w-full rounded-2xl border border-line bg-white px-3 py-2 text-charcoal";

export function PackMaker({ parent, skills, words }: { parent: Parent; skills: Skill[]; words: PackWords }) {
  const [title, setTitle] = useState("");
  const [goal, setGoal] = useState("");
  const [picked, setPicked] = useState<string[]>([]);
  const [never, setNever] = useState("");
  const [draft, setDraft] = useState<Draft | null>(null);
  const [error, setError] = useState<string | null>(null);

  const flip = (id: string) => setPicked((p) => (p.includes(id) ? p.filter((x) => x !== id) : [...p, id]));
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    if (picked.length === 0) return setError(words.pickOne);
    try {
      const body = { title, goal, skills: picked, never: ruleLines(never) };
      setDraft(await api<Draft>(parent, familyPath(parent, "experts/draft"), { method: "POST", body }));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Something went wrong.");
    }
  };

  return (
    <Card>
      <SectionTitle>{words.makerTitle}</SectionTitle>
      <p className="mt-2 text-muted">{words.makerIntro}</p>
      <form onSubmit={submit} className="mt-4 space-y-4">
        <label className="block text-brown">
          {words.fTitle}
          <input className={FIELD} value={title} onChange={(e) => setTitle(e.target.value)} maxLength={60} required />
        </label>
        <label className="block text-brown">
          {words.fGoal}
          <textarea className={FIELD} value={goal} onChange={(e) => setGoal(e.target.value)} maxLength={300} rows={2} required />
        </label>
        <fieldset>
          <legend className="text-brown">{words.fLessons}</legend>
          <div className="mt-2 grid gap-2 sm:grid-cols-2">
            {skills.map((s) => (
              <label key={s.id} className="flex items-center gap-2 text-charcoal">
                <input type="checkbox" checked={picked.includes(s.id)} onChange={() => flip(s.id)} />
                {s.title}
              </label>
            ))}
          </div>
        </fieldset>
        <label className="block text-brown">
          {words.fNever}
          <textarea className={FIELD} value={never} onChange={(e) => setNever(e.target.value)} rows={3} />
        </label>
        <button type="submit" className="rounded-2xl bg-brown px-5 py-2 text-white hover:opacity-90">
          {words.makeDraft}
        </button>
      </form>
      {error && <div className="mt-3"><ErrorNote message={error} /></div>}
      {draft && (
        <div className="mt-4">
          <p role="status" className="text-sage">{words.draftNote}</p>
          <pre className="mt-2 max-h-80 overflow-auto rounded-2xl bg-ivory p-3 text-sm">{draft.yaml}</pre>
        </div>
      )}
    </Card>
  );
}
