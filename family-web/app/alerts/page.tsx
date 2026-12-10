"use client";
import { Card, ErrorNote, Loading, PageTitle, dateOf, clockOf } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import type { Parent } from "@/lib/types";
import { useParentDay } from "@/lib/use-parent-day";
import { eventWords } from "@/lib/words";

const TONE = { high: "border-l-bad bg-bad-soft", warn: "border-l-warn bg-warn-soft", info: "border-l-line bg-card" };

function Alerts({ parent }: { parent: Parent }) {
  const { events, error, loading } = useParentDay(parent);
  if (loading) return <Loading />;
  if (error) return <ErrorNote message={error} />;
  return (
    <Card>
      <p className="mb-4 flex items-center gap-2 text-sm text-muted">
        <span className="size-2 animate-pulse rounded-full bg-sage motion-reduce:animate-none" aria-hidden /> Live: new alerts appear here as they happen.
      </p>
      {events.length === 0 ? (
        <p className="text-muted">Nothing yet.</p>
      ) : (
        <ul className="space-y-2" aria-live="polite">
          {events.map((e) => (
            <li key={e.id} className={`flex items-center gap-4 rounded-2xl border-l-4 px-4 py-3 ${TONE[e.severity] ?? TONE.info}`}>
              <span className="tnum w-32 shrink-0 text-sm text-muted">
                {dateOf(e.ts)}, {clockOf(e.ts)}
              </span>
              <span className="text-base">{eventWords(e)}</span>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

export default function AlertsPage() {
  return (
    <ForParent>
      {(p) => (
        <>
          <PageTitle title="Alerts" sub={`What Saarthi noticed on ${p.elderName}'s phone`} />
          <Alerts parent={p} />
        </>
      )}
    </ForParent>
  );
}
