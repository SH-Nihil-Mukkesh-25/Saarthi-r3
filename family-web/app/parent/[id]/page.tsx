"use client";
import { useParams } from "next/navigation";
import { useEffect } from "react";
import { Loading, NeedParent } from "@/components/bits";
import { ParentDayView } from "@/components/parent-day";
import { useParents } from "@/lib/parents-context";

export default function ParentPage() {
  const { id } = useParams<{ id: string }>();
  const { ready, parents, choose } = useParents();
  const parent = parents.find((p) => p.familyId === decodeURIComponent(id));
  useEffect(() => {
    if (parent) choose(parent.familyId);
  }, [parent, choose]);
  if (!ready) return <div className="mt-10"><Loading /></div>;
  return parent ? <ParentDayView key={parent.familyId} parent={parent} /> : <div className="mt-10"><NeedParent /></div>;
}
