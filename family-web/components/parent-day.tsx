"use client";
// The full day of one parent: status, rings, the brief, the day arc, nudges, Remind now and
// everything that happened today.
import { useEffect, useState } from "react";
import { dayStatus, todaysEvents, clock12 } from "@/lib/status";
import type { Parent } from "@/lib/types";
import { useParentDay } from "@/lib/use-parent-day";
import { eventWords } from "@/lib/words";
import { Card, ErrorNote, Loading, PageTitle, SectionTitle, StatusBadge, clockOf } from "./bits";
import { DayPath } from "./day-path";
import { MedRings } from "./med-rings";
import { NudgeList } from "./nudges";
import { RemindNow } from "./remind-now";

export function ParentDayView({ parent }: { parent: Parent }) {
  const { day, brief, events, nudges, error, loading } = useParentDay(parent);
  const [now, setNow] = useState<Date | null>(null);
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setNow(new Date());
    const t = setInterval(() => setNow(new Date()), 60_000);
    return () => clearInterval(t);
  }, []);

  if (loading || !now) return <div className="mt-10"><Loading /></div>;
  if (error || !day) {
    return (
      <div className="mt-10">
        <ErrorNote message={error ?? "Could not load the day."} />
      </div>
    );
  }
  const line = dayStatus(parent.elderName, day.dose_rings, events, now);
  const today = todaysEvents(events, now);
  return (
    <div className="space-y-6">
      <PageTitle title={line.head} sub={line.status === "ok" ? undefined : line.sub} />
      <Card>
        <div className="flex flex-col gap-6 sm:flex-row sm:items-center">
          <MedRings rings={day.dose_rings} size={132} />
          <div className="min-w-0 flex-1">
            <StatusBadge status={line.status} />
            <p className="mt-3 text-lg">{brief?.summary}</p>
            <p className="mt-1 text-muted">{brief?.learned_week}</p>
          </div>
        </div>
        <div className="mt-8">
          <DayPath rings={day.dose_rings} events={events} now={now} />
        </div>
      </Card>

      <div className="grid gap-6 lg:grid-cols-2">
        <Card>
          <SectionTitle>Saarthi noticed this week</SectionTitle>
          <div className="mt-4">
            <NudgeList nudges={nudges} />
          </div>
        </Card>
        <Card>
          <SectionTitle>Remind {parent.elderName} now</SectionTitle>
          <div className="mt-4">
            <RemindNow parent={parent} suggestions={day.dose_rings.filter((r) => r.status !== "taken").map((r) => r.label)} />
          </div>
        </Card>
      </div>

      <Card>
        <SectionTitle>Today</SectionTitle>
        {day.dose_rings.length > 0 && (
          <ul className="mt-4 flex flex-wrap gap-2">
            {day.dose_rings.map((r) => (
              <li key={r.label + r.scheduled_hhmm} className="rounded-full bg-ivory px-3 py-1.5 text-sm ring-1 ring-line">
                <span className="tnum text-muted">{clock12(r.scheduled_hhmm)}</span> {r.label}: {r.status}
              </li>
            ))}
          </ul>
        )}
        {today.length === 0 ? (
          <p className="mt-4 text-muted">A quiet day so far.</p>
        ) : (
          <ul className="mt-4 divide-y divide-line">
            {today.map((e) => (
              <li key={e.id} className="flex items-center gap-4 py-3">
                <span className="tnum w-20 shrink-0 text-sm text-muted">{clockOf(e.ts)}</span>
                <span className={e.severity === "high" ? "text-bad" : ""}>{eventWords(e)}</span>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  );
}
