"use client";
// The parents this browser has paired with, and which one is chosen (the parent switcher).
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import { STORE_KEY, addParent, parseParents, removeParent, renameParent } from "./parents";
import type { Parent } from "./types";

const CHOSEN_KEY = "saarthi.family.chosen.v1";

type Ctx = {
  ready: boolean;
  parents: Parent[];
  current: Parent | null;
  choose: (familyId: string) => void;
  add: (p: Parent) => void;
  remove: (familyId: string) => void;
  rename: (familyId: string, elderName: string) => void;
};

const ParentsContext = createContext<Ctx | null>(null);

export function ParentsProvider({ children }: { children: ReactNode }) {
  const [ready, setReady] = useState(false);
  const [parents, setParents] = useState<Parent[]>([]);
  const [chosen, setChosen] = useState<string | null>(null);

  useEffect(() => {
    // localStorage exists only in the browser, so the list is read after the first render.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setParents(parseParents(localStorage.getItem(STORE_KEY)));
    setChosen(localStorage.getItem(CHOSEN_KEY));
    setReady(true);
  }, []);

  // Every change goes through the updater with the latest list, so two cards renaming their
  // parent at the same moment cannot overwrite each other.
  const update = useCallback((change: (prev: Parent[]) => Parent[]) => {
    setParents((prev) => {
      const next = change(prev);
      if (next !== prev) localStorage.setItem(STORE_KEY, JSON.stringify(next));
      return next;
    });
  }, []);

  const choose = useCallback((familyId: string) => {
    localStorage.setItem(CHOSEN_KEY, familyId);
    setChosen(familyId);
  }, []);

  const add = useCallback(
    (p: Parent) => {
      update((prev) => addParent(prev, p));
      choose(p.familyId);
    },
    [update, choose],
  );
  const remove = useCallback((id: string) => update((prev) => removeParent(prev, id)), [update]);
  const rename = useCallback(
    (id: string, name: string) =>
      update((prev) => {
        const next = renameParent(prev, id, name);
        return next.some((p, i) => p.elderName !== prev[i]?.elderName) ? next : prev;
      }),
    [update],
  );

  const value = useMemo<Ctx>(
    () => ({
      ready,
      parents,
      current: parents.find((p) => p.familyId === chosen) ?? parents[0] ?? null,
      choose,
      add,
      remove,
      rename,
    }),
    [ready, parents, chosen, choose, add, remove, rename],
  );

  return <ParentsContext.Provider value={value}>{children}</ParentsContext.Provider>;
}

export function useParents(): Ctx {
  const ctx = useContext(ParentsContext);
  if (!ctx) throw new Error("useParents needs ParentsProvider");
  return ctx;
}
