"use client";
import { useState } from "react";
import { Card, PageTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { api, familyPath } from "@/lib/api";
import type { AskAnswer, Parent } from "@/lib/types";

const EXAMPLES = ["Were the medicines taken today?", "Any scam messages this week?", "What was learned this week?"];

function Ask({ parent }: { parent: Parent }) {
  const [question, setQuestion] = useState("");
  const [answer, setAnswer] = useState<AskAnswer | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const ask = async (q: string) => {
    const clean = q.trim();
    if (clean.length < 2) return;
    setBusy(true);
    setError(null);
    try {
      setAnswer(await api<AskAnswer>(parent, familyPath(parent, "ask"), { method: "POST", body: { question: clean.slice(0, 200) } }));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card>
      <form
        className="flex flex-col gap-2 sm:flex-row"
        onSubmit={(e) => {
          e.preventDefault();
          void ask(question);
        }}
      >
        <label htmlFor="ask" className="sr-only">Your question</label>
        <input id="ask" value={question} maxLength={200} onChange={(e) => setQuestion(e.target.value)} placeholder={`Ask about ${parent.elderName}'s day`} className="min-w-0 flex-1 rounded-full border border-line bg-ivory px-4 py-2.5" />
        <button disabled={busy || question.trim().length < 2} className="rounded-full bg-terracotta px-5 py-2.5 font-medium text-white hover:bg-terracotta-deep disabled:opacity-50">
          Ask
        </button>
      </form>
      <div className="mt-3 flex flex-wrap gap-2">
        {EXAMPLES.map((q) => (
          <button key={q} type="button" onClick={() => { setQuestion(q); void ask(q); }} className="rounded-full bg-peach px-3 py-1.5 text-sm text-brown hover:bg-peach-deep">
            {q}
          </button>
        ))}
      </div>
      {error && <p role="alert" className="mt-4 text-bad">{error}</p>}
      {answer && (
        <div className="mt-6" aria-live="polite">
          <p className="font-display text-2xl text-brown">{answer.answer}</p>
          {answer.rows.length > 0 && (
            <>
              <p className="mt-4 text-sm font-medium text-muted">From these records:</p>
              <ul className="mt-1 space-y-1 border-l-2 border-terracotta/40 pl-3 text-sm text-muted">
                {answer.rows.map((r) => <li key={r.id}>{r.text}</li>)}
              </ul>
            </>
          )}
        </div>
      )}
      <p className="mt-6 text-xs text-muted">Answers come only from Saarthi&apos;s records of the day. If it is not in the records, Saarthi says so.</p>
    </Card>
  );
}

export default function AskPage() {
  return (
    <ForParent>
      {(p) => (
        <>
          <PageTitle title="Ask about the day" />
          <Ask parent={p} />
        </>
      )}
    </ForParent>
  );
}
