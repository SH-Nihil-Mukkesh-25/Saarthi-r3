"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// The chat dock on every page (E16): a floating box that opens a side panel. Plain rules
// (lib/dock.ts) decide whether the text is a question about the day or a lesson to send.
// A lesson is never sent straight from the text: the family member taps "Send lesson" first.
import { useCallback, useEffect, useRef, useState } from "react";
import { usePathname } from "next/navigation";
import { X } from "lucide-react";
import { api, familyPath } from "@/lib/api";
import { namedParent, routeOf } from "@/lib/dock";
import { useParents } from "@/lib/parents-context";
import type { AskAnswer, Parent, Skill } from "@/lib/types";
import { useCaregiverLang } from "@/lib/use-memory";
import { dockWords, type DockWords } from "@/lib/words";
import { Bar, Bubble, MsgBody, type Msg } from "./parts";

const KEY = "saarthi.family.dock.v1";
const uid = () => `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 7)}`;

function loadMsgs(key: string): Msg[] {
  try {
    const raw: unknown = JSON.parse(sessionStorage.getItem(key) ?? "[]");
    return Array.isArray(raw) ? (raw as Msg[]) : [];
  } catch {
    return [];
  }
}

/** Skills per parent, fetched once per open page. */
function useSkills(lang: string | null) {
  const cache = useRef(new Map<string, Skill[]>());
  return useCallback(
    async (p: Parent): Promise<Skill[]> => {
      const hit = cache.current.get(p.familyId);
      if (hit) return hit;
      const q = lang ? `?lang=${lang}` : "";
      const { skills } = await api<{ skills: Skill[] }>(p, familyPath(p, "skills", q));
      cache.current.set(p.familyId, skills);
      return skills;
    },
    [lang],
  );
}

/** Answers one line of text for one parent: an ask answer, a lesson offer, or "no lesson". */
async function reply(text: string, p: Parent, skills: (p: Parent) => Promise<Skill[]>, words: DockWords): Promise<Omit<Msg, "id">> {
  const route = routeOf(text, await skills(p));
  if (route.kind === "no-lesson") return { text: words.noLesson, lessonsLink: true };
  if (route.kind === "lesson") {
    const { id, title } = route.skill;
    return { text: words.offer(title, p.elderName), offer: { skillId: id, title, familyId: p.familyId, name: p.elderName } };
  }
  const a = await api<AskAnswer>(p, familyPath(p, "ask"), { method: "POST", body: { question: text.slice(0, 200) } });
  return { text: a.answer, rows: a.rows };
}

function Panel({ current, lang }: { current: Parent; lang: string | null }) {
  const { parents } = useParents();
  const words = dockWords(lang);
  const skills = useSkills(lang);
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [msgs, setMsgs] = useState<Msg[]>([]);
  const [busy, setBusy] = useState(false);
  const end = useRef<HTMLDivElement>(null);
  const key = `${KEY}.${current.familyId}`;

  // sessionStorage exists only in the browser, so the history is read after the first render.
  // eslint-disable-next-line react-hooks/set-state-in-effect
  useEffect(() => setMsgs(loadMsgs(key)), [key]);
  useEffect(() => {
    try {
      sessionStorage.setItem(key, JSON.stringify(msgs.slice(-60)));
    } catch {
      // storage full or blocked: the chat still works for this page
    }
    end.current?.scrollIntoView({ block: "end" });
  }, [key, msgs, busy]);
  useEffect(() => {
    if (!open) return;
    const esc = (e: KeyboardEvent) => e.key === "Escape" && setOpen(false);
    window.addEventListener("keydown", esc);
    return () => window.removeEventListener("keydown", esc);
  }, [open]);

  const say = (m: Omit<Msg, "id">) => setMsgs((l) => [...l, { id: uid(), ...m }]);
  const settle = (id: string, note: string) =>
    setMsgs((l) => l.map((x) => (x.id === id ? { ...x, offer: undefined, text: note } : x)));

  async function send() {
    const t = text.trim();
    if (t.length < 2 || busy) return;
    say({ me: true, text: t });
    setText("");
    const who = namedParent(t, parents) ?? current;
    setBusy(true);
    try {
      say(await reply(t, who, skills, words));
    } catch (e) {
      say({ text: (e as Error).message });
    } finally {
      setBusy(false);
    }
  }

  async function sendLesson(m: Msg) {
    const o = m.offer;
    const p = parents.find((x) => x.familyId === o?.familyId);
    if (!o || !p) return;
    try {
      await api(p, familyPath(p, "tasks"), { method: "POST", body: { skill_id: o.skillId } });
      settle(m.id, words.sent(o.title, o.name));
    } catch (e) {
      settle(m.id, (e as Error).message);
    }
  }

  const label = words.placeholder(current.elderName);
  const bar = (floating: boolean) => (
    <Bar value={text} busy={busy} floating={floating} label={label} words={words}
      onChange={(v) => { setText(v); setOpen(true); }} onFocus={() => setOpen(true)} onSubmit={() => void send()} />
  );

  if (!open) return <div className="fixed bottom-5 left-1/2 z-30 w-[min(560px,calc(100vw-32px))] -translate-x-1/2 lg:left-[calc(50%+130px)]">{bar(true)}</div>;
  return (
    <aside aria-label={words.title} className="fixed inset-y-0 right-0 z-40 flex w-full flex-col border-l border-line bg-card shadow-[-16px_0_48px_-24px_rgba(60,40,30,.35)] sm:w-[420px]">
      <header className="flex items-center gap-2 border-b border-line px-4 py-3">
        <span className="size-2 rounded-full bg-sage" aria-hidden />
        <h2 className="flex-1 font-display text-2xl text-terracotta-deep">{words.title}</h2>
        <button type="button" onClick={() => setOpen(false)} aria-label={words.close} className="rounded-full p-2 hover:bg-peach">
          <X className="size-5" aria-hidden />
        </button>
      </header>
      <div className="flex-1 space-y-3 overflow-y-auto px-4 py-4" aria-live="polite">
        {msgs.length === 0 && <Bubble>{words.hello(current.elderName)}</Bubble>}
        {msgs.map((m) => (
          <Bubble key={m.id} me={m.me}>
            <MsgBody m={m} words={words} onSend={() => void sendLesson(m)} onSkip={() => settle(m.id, words.cancelled)} />
          </Bubble>
        ))}
        {busy && (
          <Bubble>
            <span className="inline-flex gap-1 py-1" role="status" aria-label={words.thinking}>
              {[0, 1, 2].map((i) => (
                <span key={i} className="size-1.5 animate-pulse rounded-full bg-muted motion-reduce:animate-none" style={{ animationDelay: `${i * 150}ms` }} />
              ))}
            </span>
          </Bubble>
        )}
        <div ref={end} />
      </div>
      <div className="border-t border-line px-4 pb-4 pt-3">{bar(false)}</div>
    </aside>
  );
}

/** Shown once a parent is linked, on every page except pairing. */
export function ChatDock() {
  const { ready, current } = useParents();
  const path = usePathname();
  if (!ready || !current || path === "/pair") return null;
  return <WithLang key={current.familyId} current={current} />;
}

function WithLang({ current }: { current: Parent }) {
  return <Panel current={current} lang={useCaregiverLang(current)} />;
}
