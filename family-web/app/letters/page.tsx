"use client";
import { useEffect, useState } from "react";
import { Card, ErrorNote, Loading, PageTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { api, familyPath } from "@/lib/api";
import type { Letter, Parent } from "@/lib/types";

function longDate(day: string): string {
  return new Date(`${day}T12:00:00+05:30`).toLocaleDateString("en-IN", {
    timeZone: "Asia/Kolkata",
    weekday: "long",
    day: "numeric",
    month: "long",
  });
}

function Letters({ parent }: { parent: Parent }) {
  const [letters, setLetters] = useState<Letter[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const ctl = new AbortController();
    api<{ letters: Letter[] }>(parent, familyPath(parent, "letters"), { signal: ctl.signal })
      .then((r) => setLetters(r.letters))
      .catch((e: Error) => !ctl.signal.aborted && setError(e.message));
    return () => ctl.abort();
  }, [parent]);
  if (error) return <ErrorNote message={error} />;
  if (!letters) return <Loading />;
  if (!letters.length) return <Card><p className="text-muted">No letters yet. A letter is written for each finished day that had activity.</p></Card>;
  return (
    <ul className="space-y-4">
      {letters.map((l) => (
        <li key={l.day}>
          <Card>
            <p className="text-sm font-medium uppercase tracking-wider text-terracotta-deep">{longDate(l.day)}</p>
            <p className="mt-2 font-display text-2xl text-brown">{l.summary}</p>
            {l.learned.length > 0 && <p className="mt-2 text-muted">Learned: {l.learned.join(", ")}</p>}
          </Card>
        </li>
      ))}
    </ul>
  );
}

export default function LettersPage() {
  return (
    <ForParent>
      {(p) => (
        <>
          <PageTitle title="Daily letters" sub={`One short letter for each of ${p.elderName}'s days`} />
          <Letters parent={p} />
        </>
      )}
    </ForParent>
  );
}
