"use client";
import { useEffect, useState } from "react";
import { Loading, NeedParent, PageTitle } from "@/components/bits";
import { ParentCard } from "@/components/parent-card";
import { useParents } from "@/lib/parents-context";

function greeting(now: Date): string {
  const hour = Number(now.toLocaleString("en-GB", { timeZone: "Asia/Kolkata", hour: "2-digit", hour12: false }));
  return hour < 12 ? "Good morning" : hour < 17 ? "Good afternoon" : "Good evening";
}

export default function Home() {
  const { ready, parents } = useParents();
  const [now, setNow] = useState<Date | null>(null);
  useEffect(() => {
    // The clock is the browser's, so it is read after hydration and refreshed every minute.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setNow(new Date());
    const t = setInterval(() => setNow(new Date()), 60_000);
    return () => clearInterval(t);
  }, []);

  if (!ready || !now) return <div className="mt-10"><Loading /></div>;
  const me = parents[0]?.caregiverName;
  return (
    <div>
      <PageTitle
        title={`${greeting(now)}${me ? `, ${me}` : ""}.`}
        sub={parents.length ? "Here is how everyone's day is going." : undefined}
      />
      {parents.length === 0 ? (
        <NeedParent />
      ) : (
        <div className="grid gap-6 lg:grid-cols-2">
          {parents.map((p) => (
            <ParentCard key={p.familyId} parent={p} now={now} />
          ))}
        </div>
      )}
    </div>
  );
}
