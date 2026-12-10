"use client";
// One card per parent on the home page: rings, status, the brief, a small day arc, a nudge.
import Link from "next/link";
import { ArrowUpRight } from "lucide-react";
import { dayStatus } from "@/lib/status";
import type { Parent } from "@/lib/types";
import { useParentDay } from "@/lib/use-parent-day";
import { useParents } from "@/lib/parents-context";
import { Card, ErrorNote, Loading, StatusBadge } from "./bits";
import { DayPath } from "./day-path";
import { MedRings } from "./med-rings";

export function ParentCard({ parent, now }: { parent: Parent; now: Date }) {
  const { choose } = useParents();
  const { day, brief, events, nudges, error, loading } = useParentDay(parent, false);
  if (loading) {
    return (
      <Card>
        <Loading label={`Loading ${parent.elderName}'s day`} />
      </Card>
    );
  }
  if (error || !day) {
    return (
      <Card>
        <h2 className="font-display text-3xl text-brown">{parent.elderName}</h2>
        <div className="mt-4">
          <ErrorNote message={error ?? "Could not load the day."} />
        </div>
      </Card>
    );
  }
  const line = dayStatus(parent.elderName, day.dose_rings, events, now);
  return (
    <Link
      href={`/parent/${encodeURIComponent(parent.familyId)}`}
      onClick={() => choose(parent.familyId)}
      className="group block rounded-3xl border border-line bg-card p-6 transition hover:-translate-y-0.5 hover:shadow-[0_8px_30px_-12px_rgba(185,90,53,0.35)] motion-reduce:transition-none"
    >
      <div className="flex items-start gap-5">
        <MedRings rings={day.dose_rings} size={92} />
        <div className="min-w-0 flex-1">
          <div className="flex items-center justify-between gap-3">
            <h2 className="font-display text-3xl text-brown">{parent.elderName}</h2>
            <ArrowUpRight className="size-5 text-muted transition group-hover:-translate-y-0.5 group-hover:translate-x-0.5" aria-hidden />
          </div>
          <div className="mt-2">
            <StatusBadge status={line.status} />
          </div>
          {line.status !== "ok" && <p className="mt-2 text-base">{line.sub}</p>}
        </div>
      </div>
      <p className="mt-5 text-base leading-relaxed text-muted">{brief?.summary}</p>
      <div className="mt-4">
        <DayPath rings={day.dose_rings} events={events} now={now} compact />
      </div>
      {nudges[0] && (
        <p className="mt-4 rounded-2xl bg-ivory px-4 py-3 text-sm ring-1 ring-line">
          <span className="mr-2 font-medium text-terracotta-deep">Saarthi noticed</span>
          {nudges[0].text}
        </p>
      )}
    </Link>
  );
}
