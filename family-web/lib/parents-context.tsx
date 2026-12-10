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

  const save = useCallback((next: Parent[]) => {
    localStorage.setItem(STORE_KEY, JSON.stringify(next));
    setParents(next);
  }, []);

  const choose = useCallback((familyId: string) => {
    localStorage.setItem(CHOSEN_KEY, familyId);
    setChosen(familyId);
  }, []);

  const value = useMemo<Ctx>(
    () => ({
      ready,
      parents,
      current: parents.find((p) => p.familyId === chosen) ?? parents[0] ?? null,
      choose,
      add: (p) => {
        save(addParent(parents, p));
        choose(p.familyId);
      },
      remove: (id) => save(removeParent(parents, id)),
      rename: (id, name) => {
        const next = renameParent(parents, id, name);
        if (next.some((p, i) => p.elderName !== parents[i]?.elderName)) save(next);
      },
    }),
    [ready, parents, chosen, choose, save],
  );

  return <ParentsContext.Provider value={value}>{children}</ParentsContext.Provider>;
}

export function useParents(): Ctx {
  const ctx = useContext(ParentsContext);
  if (!ctx) throw new Error("useParents needs ParentsProvider");
  return ctx;
}
