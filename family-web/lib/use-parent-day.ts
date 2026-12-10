"use client";
// Everything the day views need for one parent: today's doses, the brief, recent events and
// nudges. New events arrive live; a dose event also refreshes the rings.
import { useCallback, useEffect, useState } from "react";
import { api, familyPath } from "./api";
import { useParents } from "./parents-context";
import { followEvents } from "./sse";
import type { Brief, Day, FamilyEvent, Nudge, Parent } from "./types";

export type ParentDay = {
  day: Day | null;
  brief: Brief | null;
  events: FamilyEvent[];
  nudges: Nudge[];
  error: string | null;
  loading: boolean;
};

const EMPTY: ParentDay = { day: null, brief: null, events: [], nudges: [], error: null, loading: true };
const DOSE_KINDS = new Set(["dose_taken", "missed_dose", "dose_snoozed"]);
const HISTORY = 200;

export function useParentDay(parent: Parent | null, live = true): ParentDay {
  const { rename } = useParents();
  const [state, setState] = useState<ParentDay>(EMPTY);

  const load = useCallback(async (p: Parent, signal: AbortSignal) => {
    try {
      const [day, brief, history, nudges] = await Promise.all([
        api<Day>(p, familyPath(p, "day"), { signal }),
        api<Brief>(p, familyPath(p, "brief"), { signal }),
        api<{ events: FamilyEvent[] }>(p, familyPath(p, "events", `?limit=${HISTORY}`), { signal }),
        api<{ nudges: Nudge[] }>(p, familyPath(p, "nudges"), { signal }),
      ]);
      if (signal.aborted) return;
      // Live events that arrived while history loaded are kept (deduped by id).
      setState((s) => {
        const seen = new Set(history.events.map((e) => e.id));
        const early = s.events.filter((e) => !seen.has(e.id));
        return { day, brief, events: [...early, ...history.events], nudges: nudges.nudges, error: null, loading: false };
      });
      const elder = day.members[0]?.name;
      if (elder && elder !== p.elderName) rename(p.familyId, elder);
    } catch (e) {
      if (!signal.aborted) setState((s) => ({ ...s, error: (e as Error).message, loading: false }));
    }
  }, [rename]);

  useEffect(() => {
    if (!parent) return;
    const ctl = new AbortController();
    setState(EMPTY);
    void load(parent, ctl.signal);
    if (live) {
      followEvents(
        parent,
        (event) => {
          setState((s) => (s.events.some((e) => e.id === event.id) ? s : { ...s, events: [event, ...s.events] }));
          if (DOSE_KINDS.has(event.kind)) {
            void api<Day>(parent, familyPath(parent, "day"), { signal: ctl.signal })
              .then((day) => setState((s) => ({ ...s, day })))
              .catch(() => undefined);
          }
        },
        ctl.signal,
        () => void load(parent, ctl.signal),
      );
    }
    return () => ctl.abort();
    // The token identifies the parent; a renamed parent must not reload everything.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [parent?.familyId, parent?.token, live, load]);

  return state;
}
