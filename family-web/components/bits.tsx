"use client";
// Small shared pieces: card, title, empty and error notes, loading bar, status dot.
import Link from "next/link";
import type { ReactNode } from "react";
import type { Status } from "@/lib/status";

export function Card({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <section className={`rounded-3xl border border-line bg-card p-6 ${className}`}>{children}</section>;
}

export function PageTitle({ title, sub }: { title: string; sub?: string }) {
  return (
    <header className="mb-6 mt-6">
      <h1 className="font-display text-4xl text-brown sm:text-5xl">{title}</h1>
      {sub && <p className="mt-2 text-lg text-muted">{sub}</p>}
    </header>
  );
}

export function SectionTitle({ children }: { children: ReactNode }) {
  return <h2 className="font-display text-2xl text-brown">{children}</h2>;
}

export function Loading({ label = "Loading" }: { label?: string }) {
  return (
    <div role="status" aria-label={label} className="h-4 w-2/3 animate-pulse rounded-full bg-peach motion-reduce:animate-none" />
  );
}

export function ErrorNote({ message }: { message: string }) {
  return (
    <p role="alert" className="rounded-2xl bg-bad-soft px-4 py-3 text-bad">
      {message}
    </p>
  );
}

export function NeedParent() {
  return (
    <Card>
      <p className="text-lg">No parent is linked in this browser yet.</p>
      <p className="mt-2 text-muted">
        On your parent&apos;s phone, open Saarthi, then Settings, then Connect family, and show the pairing code.
      </p>
      <Link href="/pair" className="mt-4 inline-block rounded-full bg-terracotta px-5 py-2.5 font-medium text-white hover:bg-terracotta-deep">
        Link a parent
      </Link>
    </Card>
  );
}

export const STATUS_WORDS: Record<Status, string> = {
  ok: "Doing well",
  check: "One thing to check",
  alert: "Needs you",
};

export function StatusBadge({ status }: { status: Status }) {
  const tone =
    status === "alert" ? "bg-bad-soft text-bad" : status === "check" ? "bg-warn-soft text-warn" : "bg-sage-soft text-sage";
  const dot = status === "alert" ? "bg-bad" : status === "check" ? "bg-warn" : "bg-sage";
  return (
    <span className={`inline-flex items-center gap-2 rounded-full px-3 py-1 text-sm font-medium ${tone}`}>
      <span className={`size-2 rounded-full ${dot}`} aria-hidden />
      {STATUS_WORDS[status]}
    </span>
  );
}

export function Initials({ name, className = "" }: { name: string; className?: string }) {
  const letters = name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((w) => w[0]?.toUpperCase())
    .join("");
  return (
    <span aria-hidden className={`grid shrink-0 place-items-center rounded-full bg-peach font-semibold text-brown ${className}`}>
      {letters || "?"}
    </span>
  );
}

export function clockOf(iso: string): string {
  return new Date(iso).toLocaleTimeString("en-IN", { timeZone: "Asia/Kolkata", hour: "numeric", minute: "2-digit" });
}

export function dateOf(iso: string): string {
  return new Date(iso).toLocaleDateString("en-IN", { timeZone: "Asia/Kolkata", day: "numeric", month: "short" });
}
