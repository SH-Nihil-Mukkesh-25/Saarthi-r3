"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Loads one memory route for a parent and tells "sharing is off" apart from a real error, plus
// the family member's language (from /day) so the Memory pages speak EN, TA or HI.
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, familyPath } from "./api";
import type { Day, Parent } from "./types";
import { memoryWords, type MemoryWords } from "./words";

export const SHARING_OFF = "Memory sharing is off";

export type MemoryState<T> =
  | { status: "loading" }
  | { status: "off" }
  | { status: "error"; message: string }
  | { status: "ok"; data: T };

/** The family member's language from /day; null (English) until it arrives or on error. */
export function useCaregiverLang(parent: Parent): string | null {
  const [lang, setLang] = useState<string | null>(null);
  useEffect(() => {
    const ctl = new AbortController();
    api<Day>(parent, familyPath(parent, "day"), { signal: ctl.signal })
      .then((d) => setLang(d.caregiver_language))
      .catch(() => undefined); // English is a fine fallback; the page shows its own errors
    return () => ctl.abort();
  }, [parent]);
  return lang;
}

export function useMemoryWords(parent: Parent): MemoryWords {
  return memoryWords(useCaregiverLang(parent));
}

export function useMemoryRoute<T>(parent: Parent, route: string): { state: MemoryState<T>; reload: () => void } {
  const [state, setState] = useState<MemoryState<T>>({ status: "loading" });
  const [tick, setTick] = useState(0);
  const reload = useCallback(() => setTick((t) => t + 1), []);
  useEffect(() => {
    const ctl = new AbortController();
    api<T>(parent, familyPath(parent, route), { signal: ctl.signal })
      .then((data) => setState({ status: "ok", data }))
      .catch((e: unknown) => {
        if (ctl.signal.aborted) return;
        if (e instanceof ApiError && e.status === 403 && e.detail === SHARING_OFF) return setState({ status: "off" });
        setState({ status: "error", message: e instanceof Error ? e.message : "Something went wrong." });
      });
    return () => ctl.abort();
  }, [parent, route, tick]);
  return { state, reload };
}
