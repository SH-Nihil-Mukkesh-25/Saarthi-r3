"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Maga port E19: ticks for the setup steps her phone reports (Maga's setup page, Saarthi's look).
import { useEffect, useState } from "react";
import { Check, Circle } from "lucide-react";
import { Card, SectionTitle } from "@/components/bits";
import { api, familyPath } from "@/lib/api";
import { SETUP_STEPS, setupProgress, type Setup } from "@/lib/setup";
import type { Parent } from "@/lib/types";
import { useCaregiverLang } from "@/lib/use-memory";
import { setupWords } from "@/lib/words";

const REFRESH_MS = 20_000;

export function SetupTicks({ parent }: { parent: Parent }) {
  const words = setupWords(useCaregiverLang(parent));
  const [setup, setSetup] = useState<Setup | null>(null);

  useEffect(() => {
    const ctl = new AbortController();
    const load = () =>
      api<Setup>(parent, familyPath(parent, "setup"), { signal: ctl.signal })
        .then(setSetup)
        .catch(() => undefined); // the card stays hidden; pairing itself still works
    void load();
    const timer = window.setInterval(() => void load(), REFRESH_MS);
    return () => {
      ctl.abort();
      window.clearInterval(timer);
    };
  }, [parent]);

  if (!setup) return null;
  const { done, total, reported } = setupProgress(setup);
  return (
    <Card className="mt-6">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <SectionTitle>{words.title(parent.elderName)}</SectionTitle>
        {reported && <span className="tnum text-sm text-muted">{words.progress(done, total)}</span>}
      </div>
      {!reported && <p className="mt-2 text-muted">{words.waiting(parent.elderName)}</p>}
      <ul className="mt-4 space-y-2">
        {SETUP_STEPS.map((k) => {
          const on = setup.steps[k];
          return (
            <li key={k} className="flex items-center gap-3">
              <span className={`grid size-7 shrink-0 place-items-center rounded-full ${on ? "bg-sage text-white" : "ring-1 ring-line text-muted"}`} aria-hidden>
                {on ? <Check className="size-4" /> : <Circle className="size-2" />}
              </span>
              <span className={on ? "text-charcoal" : "text-muted"}>{words.steps[k]}</span>
              <span className="sr-only">{on ? words.done : words.notYet}</span>
            </li>
          );
        })}
      </ul>
      {reported && done < total && <p className="mt-4 text-sm text-muted">{words.hint}</p>}
    </Card>
  );
}
