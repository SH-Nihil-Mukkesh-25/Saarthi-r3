"use client";
// The frame of every page: navigation and the parent switcher (one entry per linked parent).
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState, type ReactNode } from "react";
import { Bell, BookOpen, Brain, Home, Mail, Menu, MessageCircleQuestion, Network, Pill, Plus, Settings, Sun, X, Library, History } from "lucide-react";
import { useParents } from "@/lib/parents-context";
import { Initials } from "./bits";
import { ChatDock } from "./dock/chat-dock";

/** The longest nav link the path is under, so /lessons/packs does not also light up /lessons. */
function activeHref(path: string): string | undefined {
  return NAV.map((n) => n.href)
    .filter((h) => (h === "/" ? path === "/" : path === h || path.startsWith(`${h}/`)))
    .sort((a, b) => b.length - a.length)[0];
}

const NAV = [
  { href: "/", label: "Home", icon: Home },
  { href: "/today", label: "Today", icon: Sun },
  { href: "/medicines", label: "Medicines", icon: Pill },
  { href: "/alerts", label: "Alerts", icon: Bell },
  { href: "/history", label: "History", icon: History },
  { href: "/lessons", label: "Lessons", icon: BookOpen },
  { href: "/lessons/packs", label: "Lesson packs", icon: Library },
  { href: "/ask", label: "Ask about the day", icon: MessageCircleQuestion },
  { href: "/letters", label: "Daily letters", icon: Mail },
  { href: "/memory", label: "Memory", icon: Network },
  { href: "/remembers", label: "What Saarthi keeps", icon: Brain },
  { href: "/settings", label: "Settings", icon: Settings },
];

function Nav({ onPick }: { onPick: () => void }) {
  const path = usePathname();
  const { parents, current, choose } = useParents();
  return (
    <nav aria-label="Main" className="flex h-full flex-col gap-6">
      <Link href="/" onClick={onPick} className="font-display text-3xl text-terracotta-deep">
        Saarthi <span className="text-lg text-muted">for Family</span>
      </Link>
      {parents.length > 0 && (
        <div>
          <p className="mb-2 text-xs font-medium uppercase tracking-wider text-muted">Parents</p>
          <ul className="space-y-1">
            {parents.map((p) => {
              const on = p.familyId === current?.familyId;
              return (
                <li key={p.familyId}>
                  <button
                    type="button"
                    aria-pressed={on}
                    onClick={() => {
                      choose(p.familyId);
                      onPick();
                    }}
                    className={`flex w-full items-center gap-3 rounded-2xl px-3 py-2 text-left ${on ? "bg-peach text-brown" : "hover:bg-peach/60"}`}
                  >
                    <Initials name={p.elderName} className="size-8 text-xs" />
                    <span className="truncate font-medium">{p.elderName}</span>
                  </button>
                </li>
              );
            })}
          </ul>
        </div>
      )}
      <Link href="/pair" onClick={onPick} className="flex items-center gap-2 rounded-2xl px-3 py-2 text-brown hover:bg-peach/60">
        <Plus className="size-4" aria-hidden /> Link a parent
      </Link>
      <ul className="space-y-1">
        {NAV.map(({ href, label, icon: Icon }) => {
          const on = href === activeHref(path);
          return (
            <li key={href}>
              <Link
                href={href}
                onClick={onPick}
                aria-current={on ? "page" : undefined}
                className={`flex items-center gap-3 rounded-2xl px-3 py-2 ${on ? "bg-terracotta text-white" : "text-charcoal hover:bg-peach/60"}`}
              >
                <Icon className="size-4" aria-hidden /> {label}
              </Link>
            </li>
          );
        })}
      </ul>
      <p className="mt-auto text-xs text-muted">
        Saarthi guides; your parent does every tap. You see summaries only, never messages or screens.
      </p>
    </nav>
  );
}

export function Shell({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState(false);
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && setOpen(false);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open]);
  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[260px_1fr]">
      <aside className="hidden border-r border-line bg-card px-5 py-6 lg:block">
        <div className="sticky top-6 h-[calc(100dvh-3rem)]">
          <Nav onPick={() => undefined} />
        </div>
      </aside>
      <div className="flex items-center justify-between border-b border-line bg-card px-4 py-3 lg:hidden">
        <Link href="/" className="font-display text-2xl text-terracotta-deep">
          Saarthi
        </Link>
        <button type="button" onClick={() => setOpen(true)} aria-label="Open menu" className="rounded-full p-2 hover:bg-peach">
          <Menu className="size-6" aria-hidden />
        </button>
      </div>
      {open && (
        <div className="fixed inset-0 z-50 bg-charcoal/40 lg:hidden" onClick={() => setOpen(false)}>
          <div role="dialog" aria-modal="true" aria-label="Menu" className="h-full w-[280px] overflow-y-auto bg-card px-5 py-6" onClick={(e) => e.stopPropagation()}>
            <button type="button" onClick={() => setOpen(false)} aria-label="Close menu" className="mb-4 rounded-full p-2 hover:bg-peach">
              <X className="size-5" aria-hidden />
            </button>
            <Nav onPick={() => setOpen(false)} />
          </div>
        </div>
      )}
      <main className="mx-auto w-full max-w-[1080px] px-4 pb-24 sm:px-8">{children}</main>
      <ChatDock />
    </div>
  );
}
