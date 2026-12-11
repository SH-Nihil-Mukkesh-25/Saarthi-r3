"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// The chat dock's small pieces in Saarthi's look: message bubble, the lesson offer, the input bar.
import Link from "next/link";
import type { FormEvent, ReactNode } from "react";
import { ArrowUp, Sparkles } from "lucide-react";
import type { DockWords } from "@/lib/words";

export type Msg = {
  id: string;
  me?: boolean;
  text?: string;
  rows?: { id: string; text: string }[];
  offer?: { skillId: string; title: string; familyId: string; name: string };
  lessonsLink?: boolean;
};

export function Bubble({ me, children }: { me?: boolean; children: ReactNode }) {
  return (
    <div className={`flex ${me ? "justify-end" : ""}`}>
      <div
        className={`max-w-[85%] rounded-3xl px-4 py-2.5 leading-snug ${
          me ? "rounded-br-md bg-terracotta text-white" : "rounded-bl-md border border-line bg-ivory text-charcoal"
        }`}
      >
        {children}
      </div>
    </div>
  );
}

export function MsgBody({ m, words, onSend, onSkip }: { m: Msg; words: DockWords; onSend: () => void; onSkip: () => void }) {
  return (
    <>
      {m.text}
      {m.rows && m.rows.length > 0 && (
        <span className="mt-2 block border-l-2 border-terracotta/40 pl-3 text-sm text-muted">
          <span className="block font-medium">{words.fromRecords}</span>
          {m.rows.map((r) => <span key={r.id} className="block">{r.text}</span>)}
        </span>
      )}
      {m.offer && (
        <span className="mt-3 flex flex-wrap gap-2">
          <button type="button" onClick={onSend} className="rounded-full bg-terracotta px-4 py-1.5 text-sm font-medium text-white hover:bg-terracotta-deep">
            {words.sendLesson}
          </button>
          <button type="button" onClick={onSkip} className="rounded-full bg-peach px-4 py-1.5 text-sm text-brown hover:bg-peach-deep">
            {words.notNow}
          </button>
        </span>
      )}
      {m.lessonsLink && (
        <Link href="/lessons" className="mt-2 block text-sm font-medium text-sage underline-offset-2 hover:underline">
          {words.seeLessons}
        </Link>
      )}
    </>
  );
}

type BarProps = {
  value: string;
  busy: boolean;
  floating: boolean;
  label: string;
  words: DockWords;
  onChange: (v: string) => void;
  onFocus: () => void;
  onSubmit: () => void;
};

export function Bar({ value, busy, floating, label, words, onChange, onFocus, onSubmit }: BarProps) {
  const submit = (e: FormEvent) => {
    e.preventDefault();
    onSubmit();
  };
  return (
    <form
      onSubmit={submit}
      className={`flex items-center gap-2 rounded-full border border-line bg-card py-1.5 pl-4 pr-1.5 focus-within:border-terracotta ${
        floating ? "shadow-[0_12px_32px_-16px_rgba(60,40,30,.45)]" : ""
      }`}
    >
      <Sparkles className="size-4 shrink-0 text-terracotta" aria-hidden />
      <input
        value={value}
        maxLength={200}
        onChange={(e) => onChange(e.target.value)}
        onFocus={onFocus}
        autoFocus={!floating}
        placeholder={label}
        aria-label={label}
        className="h-9 min-w-0 flex-1 bg-transparent outline-none placeholder:text-muted"
      />
      <button
        type="submit"
        disabled={busy || value.trim().length < 2}
        aria-label={words.send}
        className="grid size-9 place-items-center rounded-full bg-terracotta text-white hover:bg-terracotta-deep disabled:opacity-50"
      >
        <ArrowUp className="size-4" aria-hidden />
      </button>
    </form>
  );
}
