"use client";
import { useCallback, useEffect, useState } from "react";
import { Card, ErrorNote, Loading, PageTitle, SectionTitle, dateOf, clockOf } from "@/components/bits";
import { ForParent } from "@/components/for-parent";
import { api, familyPath } from "@/lib/api";
import type { Parent, Skill, Task } from "@/lib/types";

const STATUS: Record<string, string> = {
  sent: "Waiting for a yes",
  accepted: "Learning now",
  declined: "Said not now",
  stopped: "Stopped partway",
  done: "Finished",
  expired: "No answer in 2 hours",
};

function Lessons({ parent }: { parent: Parent }) {
  const [skills, setSkills] = useState<Skill[] | null>(null);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);

  const fetchBoth = useCallback(
    () =>
      Promise.all([
        api<{ skills: Skill[] }>(parent, familyPath(parent, "skills")),
        api<{ tasks: Task[] }>(parent, familyPath(parent, "tasks")),
      ]),
    [parent],
  );
  const refresh = useCallback(async () => {
    const [s, t] = await fetchBoth();
    setSkills(s.skills);
    setTasks(t.tasks);
  }, [fetchBoth]);

  useEffect(() => {
    let live = true;
    fetchBoth()
      .then(([s, t]) => {
        if (!live) return;
        setSkills(s.skills);
        setTasks(t.tasks);
      })
      .catch((e: Error) => live && setError(e.message));
    return () => {
      live = false;
    };
  }, [fetchBoth]);

  const send = async (skill: Skill) => {
    setNote(null);
    try {
      await api(parent, familyPath(parent, "tasks"), { method: "POST", body: { skill_id: skill.id } });
      setNote(`Sent. ${parent.elderName} will be asked "${skill.title}?" and chooses yes or no.`);
      await refresh();
    } catch (e) {
      setNote((e as Error).message);
    }
  };

  if (error) return <ErrorNote message={error} />;
  if (!skills) return <Loading />;
  const title = (id: string) => skills.find((s) => s.id === id)?.title ?? id;
  return (
    <div className="grid gap-6 lg:grid-cols-[1fr_380px]">
      <Card>
        <SectionTitle>Send a lesson</SectionTitle>
        <p className="mt-1 text-muted">Saarthi asks first. Nothing starts unless {parent.elderName} says yes, and every tap is theirs.</p>
        <ul className="mt-4 grid gap-2 sm:grid-cols-2">
          {skills.map((s) => (
            <li key={s.id}>
              <button type="button" onClick={() => void send(s)} className="w-full rounded-2xl bg-ivory px-4 py-3 text-left ring-1 ring-line hover:bg-peach">
                {s.title}
              </button>
            </li>
          ))}
        </ul>
        {note && <p role="status" className="mt-4 text-sm text-brown">{note}</p>}
      </Card>
      <Card>
        <SectionTitle>Sent lessons</SectionTitle>
        {tasks.length === 0 ? (
          <p className="mt-3 text-muted">None yet.</p>
        ) : (
          <ul className="mt-3 divide-y divide-line">
            {tasks.map((t) => (
              <li key={t.task_id} className="py-3">
                <p>{title(t.skill_id)}</p>
                <p className="text-sm text-muted">
                  {STATUS[t.status] ?? t.status} · {dateOf(t.created_at)}, {clockOf(t.created_at)}
                </p>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  );
}

export default function LessonsPage() {
  return (
    <ForParent>
      {(p) => (
        <>
          <PageTitle title="Lessons" sub={`Teach ${p.elderName} something new, step by step`} />
          <Lessons parent={p} />
        </>
      )}
    </ForParent>
  );
}
