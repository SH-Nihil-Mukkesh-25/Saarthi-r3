"use client";
import { AddMedicine } from "@/components/add-medicine";
import { Card, ErrorNote, Loading, PageTitle, SectionTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { MedRings } from "@/components/med-rings";
import { RemindNow } from "@/components/remind-now";
import { clock12 } from "@/lib/status";
import type { DoseStatus, Parent } from "@/lib/types";
import { useParentDay } from "@/lib/use-parent-day";
import { addMedWords } from "@/lib/words";

const WORDS: Record<DoseStatus, { text: string; tone: string }> = {
  taken: { text: "Taken", tone: "bg-sage-soft text-sage" },
  due: { text: "Due", tone: "bg-warn-soft text-warn" },
  snoozed: { text: "Snoozed", tone: "bg-warn-soft text-warn" },
  skipped: { text: "Missed", tone: "bg-bad-soft text-bad" },
  missed: { text: "Missed", tone: "bg-bad-soft text-bad" },
};

function Medicines({ parent }: { parent: Parent }) {
  const { day, error, loading } = useParentDay(parent);
  if (loading) return <Loading />;
  if (error || !day) return <ErrorNote message={error ?? "Could not load medicines."} />;
  const rings = [...day.dose_rings].sort((a, b) => a.scheduled_hhmm.localeCompare(b.scheduled_hhmm));
  return (
    <div className="space-y-6">
      <Card>
        <div className="flex flex-col gap-6 sm:flex-row sm:items-start">
          <MedRings rings={rings} size={120} />
          <div className="min-w-0 flex-1">
            <SectionTitle>Today&apos;s doses</SectionTitle>
            {rings.length === 0 ? (
              <p className="mt-3 text-muted">No medicine reminders are shared yet.</p>
            ) : (
              <ul className="mt-3 divide-y divide-line">
                {rings.map((r) => (
                  <li key={r.label + r.scheduled_hhmm} className="flex items-center gap-4 py-3">
                    <span className="tnum w-20 shrink-0 text-muted">{clock12(r.scheduled_hhmm)}</span>
                    <span className="min-w-0 flex-1 text-lg">{r.label}</span>
                    <span className={`rounded-full px-3 py-1 text-sm font-medium ${WORDS[r.status]?.tone ?? ""}`}>
                      {WORDS[r.status]?.text ?? r.status}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      </Card>
      <Card>
        <SectionTitle>Remind now</SectionTitle>
        <div className="mt-4">
          <RemindNow parent={parent} suggestions={rings.filter((r) => r.status !== "taken").map((r) => r.label)} />
        </div>
      </Card>
      <Card>
        <SectionTitle>{addMedWords(day.caregiver_language).title}</SectionTitle>
        <div className="mt-4">
          <AddMedicine parent={parent} lang={day.caregiver_language} />
        </div>
      </Card>
      <p className="text-sm text-muted">
        Reminders are set on {parent.elderName}&apos;s phone and ring there even without internet.
      </p>
    </div>
  );
}

export default function MedicinesPage() {
  return (
    <ForParent>
      {(p) => (
        <>
          <PageTitle title="Medicines" sub={`${p.elderName}'s doses today`} />
          <Medicines parent={p} />
        </>
      )}
    </ForParent>
  );
}
