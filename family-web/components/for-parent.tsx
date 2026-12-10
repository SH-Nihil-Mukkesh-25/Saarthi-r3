"use client";
// Renders a page for the chosen parent, or the "link a parent" card when there is none.
import type { ReactNode } from "react";
import { useParents } from "@/lib/parents-context";
import type { Parent } from "@/lib/types";
import { Loading, NeedParent } from "./bits";

export function ForParent({ children }: { children: (parent: Parent) => ReactNode }) {
  const { ready, current } = useParents();
  if (!ready) return <div className="mt-10"><Loading /></div>;
  if (!current) return <div className="mt-10"><NeedParent /></div>;
  return <div key={current.familyId}>{children(current)}</div>;
}
