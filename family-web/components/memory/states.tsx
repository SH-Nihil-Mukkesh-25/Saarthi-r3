"use client";
// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Loading, sharing-off and error notes shared by the Memory pages.
import type { ReactNode } from "react";
import { Card, ErrorNote, Loading } from "@/components/bits";
import type { MemoryState } from "@/lib/use-memory";
import type { MemoryWords } from "@/lib/words";

export function MemoryGate<T>({
  state,
  words,
  name,
  children,
}: {
  state: MemoryState<T>;
  words: MemoryWords;
  name: string;
  children: (data: T) => ReactNode;
}) {
  if (state.status === "loading") return <Loading />;
  if (state.status === "off") return <Card><p className="text-lg text-muted">{words.off(name)}</p></Card>;
  if (state.status === "error") return <ErrorNote message={state.message || words.unreachable} />;
  return <>{children(state.data)}</>;
}

export function EmptyNote({ text }: { text: string }) {
  return <Card><p className="text-muted">{text}</p></Card>;
}
