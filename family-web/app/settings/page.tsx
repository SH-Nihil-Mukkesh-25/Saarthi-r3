"use client";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { Card, ErrorNote, Loading, PageTitle, SectionTitle } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { ProfileForm } from "@/components/profile-form";
import { api, familyPath } from "@/lib/api";
import { useParents } from "@/lib/parents-context";
import type { Day, Member, Parent } from "@/lib/types";

function Settings({ parent }: { parent: Parent }) {
  const router = useRouter();
  const { remove, add } = useParents();
  const [members, setMembers] = useState<Member[] | null>(null);
  const [day, setDay] = useState<Day | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const ctl = new AbortController();
    Promise.all([
      api<{ members: Member[] }>(parent, familyPath(parent, "members"), { signal: ctl.signal }),
      api<Day>(parent, familyPath(parent, "day"), { signal: ctl.signal }),
    ])
      .then(([m, d]) => {
        setMembers(m.members);
        setDay(d);
      })
      .catch((e: Error) => !ctl.signal.aborted && setError(e.message));
    return () => ctl.abort();
  }, [parent]);

  const leave = async () => {
    if (!window.confirm(`Stop following ${parent.elderName}? You will need a new code from their phone to come back.`)) return;
    try {
      await api(parent, familyPath(parent, "leave"), { method: "POST" });
    } catch {
      // Already unlinked on the server; forgetting it here is still right.
    }
    remove(parent.familyId);
    router.push("/");
  };

  if (error) return <ErrorNote message={error} />;
  if (!members || !day) return <Loading />;
  return (
    <div className="space-y-6">
      <Card>
        <SectionTitle>About you</SectionTitle>
        <div className="mt-4">
          <ProfileForm
            parent={parent}
            initial={{ name: day.caregiver_name, relation: day.caregiver_relation, language: day.caregiver_language }}
            onSaved={(name) => add({ ...parent, caregiverName: name })}
          />
        </div>
      </Card>
      <Card>
        <SectionTitle>Family following {parent.elderName}</SectionTitle>
        <ul className="mt-3 divide-y divide-line">
          {members.map((m) => (
            <li key={m.id} className="flex items-center justify-between py-3">
              <span>
                {m.name}
                {m.relation && <span className="text-muted"> · {m.relation}</span>}
              </span>
              {m.you && <span className="rounded-full bg-peach px-2.5 py-0.5 text-xs text-brown">You</span>}
            </li>
          ))}
        </ul>
        <p className="mt-3 text-sm text-muted">{parent.elderName} can turn off family sharing from their phone at any time.</p>
      </Card>
      <Card>
        <SectionTitle>Stop following</SectionTitle>
        <p className="mt-2 text-muted">You stop seeing {parent.elderName}&apos;s day. Other family members keep theirs.</p>
        <button type="button" onClick={() => void leave()} className="mt-4 rounded-full border border-bad px-5 py-2.5 font-medium text-bad hover:bg-bad-soft">
          Stop following {parent.elderName}
        </button>
      </Card>
    </div>
  );
}

export default function SettingsPage() {
  return (
    <ForParent>
      {(p) => (
        <>
          <PageTitle title="Settings" sub={`For ${p.elderName}`} />
          <Settings parent={p} />
        </>
      )}
    </ForParent>
  );
}
