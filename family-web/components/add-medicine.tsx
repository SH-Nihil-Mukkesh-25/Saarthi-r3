"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Maga port E04: the family adds a medicine reminder. The server only relays it; the phone saves it
// as a family reminder, which rings only while the parent allows reminders from family.
import { useState } from "react";
import { api, familyPath } from "@/lib/api";
import type { Parent } from "@/lib/types";
import { addMedWords } from "@/lib/words";

const LABEL_MAX = 40;
const MAX_TIMES = 6;
const LOOKS_SENSITIVE = /\d{4,}/; // same rule as Remind now and the phone

const field = "rounded-2xl border border-line bg-ivory px-3 py-2 text-base text-charcoal";

export function AddMedicine({ parent, lang }: { parent: Parent; lang: string | null }) {
  const w = addMedWords(lang);
  const [label, setLabel] = useState("");
  const [times, setTimes] = useState<string[]>(["08:00"]);
  const [purpose, setPurpose] = useState("");
  const [note, setNote] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const setTime = (i: number, v: string) => setTimes((ts) => ts.map((t, j) => (j === i ? v : t)));
  const send = async () => {
    const clean = label.trim().slice(0, LABEL_MAX);
    const picked = [...new Set(times.filter(Boolean))];
    if (!clean || picked.length === 0) return;
    if (LOOKS_SENSITIVE.test(clean)) return setNote({ ok: false, text: w.noNumbers });
    setBusy(true);
    try {
      const body = { label: clean, times: picked, ...(purpose ? { purpose } : {}) };
      await api(parent, familyPath(parent, "medicine"), { method: "POST", body });
      setNote({ ok: true, text: w.sent(parent.elderName) });
      setLabel("");
    } catch (e) {
      setNote({ ok: false, text: (e as Error).message });
    } finally {
      setBusy(false);
    }
  };

  return (
    <form
      className="space-y-4"
      onSubmit={(e) => {
        e.preventDefault();
        void send();
      }}
    >
      <p className="text-muted">{w.intro(parent.elderName)}</p>
      <label className="flex flex-col gap-1 text-brown">
        {w.name}
        <input value={label} maxLength={LABEL_MAX} onChange={(e) => setLabel(e.target.value)} placeholder={w.namePlaceholder} className={field} />
      </label>
      <fieldset className="space-y-2">
        <legend className="text-brown">{w.times}</legend>
        {times.map((t, i) => (
          <div key={i} className="flex items-center gap-2">
            <input type="time" value={t} onChange={(e) => setTime(i, e.target.value)} aria-label={`${w.times} ${i + 1}`} className={field} />
            {times.length > 1 && (
              <button type="button" onClick={() => setTimes((ts) => ts.filter((_, j) => j !== i))} className="text-sm text-muted underline">
                {w.removeTime}
              </button>
            )}
          </div>
        ))}
        {times.length < MAX_TIMES && (
          <button type="button" onClick={() => setTimes((ts) => [...ts, "20:00"])} className="text-sm text-terracotta-deep underline">
            {w.addTime}
          </button>
        )}
      </fieldset>
      <label className="flex flex-col gap-1 text-brown">
        {w.purpose}
        <select value={purpose} onChange={(e) => setPurpose(e.target.value)} className={field}>
          {Object.entries(w.purposes).map(([k, v]) => (
            <option key={k} value={k}>{v}</option>
          ))}
        </select>
      </label>
      <button disabled={busy || !label.trim()} className="rounded-full bg-terracotta px-5 py-2.5 font-medium text-white hover:bg-terracotta-deep disabled:opacity-50">
        {w.send}
      </button>
      {note && <p role={note.ok ? "status" : "alert"} className={note.ok ? "text-sage" : "text-bad"}>{note.text}</p>}
    </form>
  );
}
