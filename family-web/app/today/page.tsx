"use client";
import { Loading, NeedParent } from "@/components/bits";
import { ParentDayView } from "@/components/parent-day";
import { useParents } from "@/lib/parents-context";

export default function TodayPage() {
  const { ready, current } = useParents();
  if (!ready) return <div className="mt-10"><Loading /></div>;
  return current ? <ParentDayView key={current.familyId} parent={current} /> : <div className="mt-10"><NeedParent /></div>;
}
