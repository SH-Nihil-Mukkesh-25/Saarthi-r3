"use client";
// The family member's name, relation and language for one parent (POST /profile).
import { useState } from "react";
import { api, familyPath } from "@/lib/api";
import type { Lang, Parent } from "@/lib/types";

export const RELATIONS = ["son", "daughter", "grandson", "granddaughter", "nephew", "niece", "sibling", "spouse", "other"] as const;
export const LANGS: { id: Lang; label: string }[] = [
  { id: "en", label: "English" },
  { id: "ta", label: "தமிழ்" },
  { id: "hi", label: "हिन्दी" },
];

export function ProfileForm({
  parent,
  initial,
  onSaved,
}: {
  parent: Parent;
  initial?: { name?: string; relation?: string | null; language?: Lang };
  onSaved?: (name: string) => void;
}) {
  const [name, setName] = useState(initial?.name ?? parent.caregiverName);
  const [relation, setRelation] = useState<string>(initial?.relation ?? "son");
  const [language, setLanguage] = useState<Lang>(initial?.language ?? "en");
  const [note, setNote] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const save = async () => {
    setBusy(true);
    try {
      await api(parent, familyPath(parent, "profile"), {
        method: "POST",
        body: { display_name: name.trim(), relation, language },
      });
      setNote({ ok: true, text: "Saved." });
      onSaved?.(name.trim());
    } catch (e) {
      setNote({ ok: false, text: (e as Error).message });
    } finally {
      setBusy(false);
    }
  };

  return (
    <form
      className="grid gap-4 sm:grid-cols-3"
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <label className="grid gap-1 text-sm text-muted">
        Your name
        <input required maxLength={40} value={name} onChange={(e) => setName(e.target.value)} className="rounded-2xl border border-line bg-ivory px-3 py-2 text-base text-charcoal" />
      </label>
      <label className="grid gap-1 text-sm text-muted">
        You are their
        <select value={relation} onChange={(e) => setRelation(e.target.value)} className="rounded-2xl border border-line bg-ivory px-3 py-2 text-base capitalize text-charcoal">
          {RELATIONS.map((r) => <option key={r} value={r}>{r}</option>)}
        </select>
      </label>
      <label className="grid gap-1 text-sm text-muted">
        Your language
        <select value={language} onChange={(e) => setLanguage(e.target.value as Lang)} className="rounded-2xl border border-line bg-ivory px-3 py-2 text-base text-charcoal">
          {LANGS.map((l) => <option key={l.id} value={l.id}>{l.label}</option>)}
        </select>
      </label>
      <div className="flex items-center gap-4 sm:col-span-3">
        <button disabled={busy || !name.trim()} className="rounded-full bg-terracotta px-5 py-2.5 font-medium text-white hover:bg-terracotta-deep disabled:opacity-50">
          Save
        </button>
        {note && <p role="status" className={note.ok ? "text-sage" : "text-bad"}>{note.text}</p>}
      </div>
    </form>
  );
}
