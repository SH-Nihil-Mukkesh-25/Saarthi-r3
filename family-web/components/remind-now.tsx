"use client";
// "Remind now": the phone speaks a short reminder the next time Saarthi checks in (app open).
import { useState } from "react";
import { api, familyPath } from "@/lib/api";
import type { Parent } from "@/lib/types";

const LABEL_MAX = 40;
// Same rule as the phone: no long digit runs (OTPs, account numbers) in a reminder label.
const LOOKS_SENSITIVE = /\d{4,}/;

export function RemindNow({ parent, suggestions }: { parent: Parent; suggestions: string[] }) {
  const [label, setLabel] = useState("");
  const [note, setNote] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const send = async (text: string) => {
    const clean = text.trim().slice(0, LABEL_MAX);
    if (!clean) return;
    if (LOOKS_SENSITIVE.test(clean)) {
      setNote({ ok: false, text: "Please leave out numbers like codes or account numbers." });
      return;
    }
    setBusy(true);
    try {
      await api(parent, familyPath(parent, "remind-now"), { method: "POST", body: { label: clean } });
      setNote({ ok: true, text: `Sent. ${parent.elderName}'s phone will say: "${clean}".` });
      setLabel("");
    } catch (e) {
      setNote({ ok: false, text: (e as Error).message });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div>
      <form
        className="flex flex-col gap-2 sm:flex-row"
        onSubmit={(e) => {
          e.preventDefault();
          void send(label);
        }}
      >
        <label htmlFor="remind-label" className="sr-only">
          Reminder
        </label>
        <input
          id="remind-label"
          value={label}
          maxLength={LABEL_MAX}
          onChange={(e) => setLabel(e.target.value)}
          placeholder="e.g. Evening BP tablet"
          className="min-w-0 flex-1 rounded-full border border-line bg-ivory px-4 py-2.5 text-base"
        />
        <button disabled={busy || !label.trim()} className="rounded-full bg-terracotta px-5 py-2.5 font-medium text-white hover:bg-terracotta-deep disabled:opacity-50">
          Remind now
        </button>
      </form>
      {suggestions.length > 0 && (
        <div className="mt-3 flex flex-wrap gap-2">
          {suggestions.map((s) => (
            <button key={s} type="button" disabled={busy} onClick={() => void send(s)} className="rounded-full bg-peach px-3 py-1.5 text-sm text-brown hover:bg-peach-deep">
              {s}
            </button>
          ))}
        </div>
      )}
      {note && (
        <p role="status" className={`mt-3 text-sm ${note.ok ? "text-sage" : "text-bad"}`}>
          {note.text}
        </p>
      )}
      <p className="mt-2 text-xs text-muted">It is spoken when Saarthi is open on the phone.</p>
    </div>
  );
}
