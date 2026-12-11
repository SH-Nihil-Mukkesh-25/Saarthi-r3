// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// The chat dock's rules (E16): one box, and plain rules decide whether the text is a question
// about the day (POST ask) or a lesson to send (POST tasks). No model guesses; a lesson is only
// offered when the text asks to teach and names a lesson Saarthi has.
import type { Parent, Skill } from "./types";

export type Route = { kind: "ask" } | { kind: "lesson"; skill: Skill } | { kind: "no-lesson" };

const QUESTION = /^(did|does|do|has|have|had|is|was|are|were|what|what's|whats|when|where|which|who|why|how many|how much|how is|how was|any|tell me|क्या|कब|कितन)/i;
const TEACH = /\b(teach|show (her|him|them|amma|appa|mom|dad|mum)?\s*how|lesson|learn to|help (her|him|them) (to )?(learn|use))\b|सिखा|சொல்லிக்கொடு|கற்று/i;
const FILLER = new Set([
  "a", "an", "the", "to", "on", "in", "of", "for", "and", "with", "how", "her", "his", "him", "them",
  "make", "turn", "use", "open", "send", "app", "phone", "teach", "show", "lesson", "learn", "help",
]);

function words(text: string): string[] {
  return text
    .toLowerCase()
    .split(/[^\p{L}\p{N}]+/u)
    .filter((w) => w.length > 1 && !FILLER.has(w));
}

/** Same word, or two long words that share their first five letters (brighter, brightness). */
function same(a: string, b: string): boolean {
  return a === b || (a.length >= 5 && b.length >= 5 && a.slice(0, 5) === b.slice(0, 5));
}

/** The lesson whose title shares the most words with the text, or null when none does. */
export function skillFor(text: string, skills: Skill[]): Skill | null {
  const said = words(text);
  let best: Skill | null = null;
  let bestScore = 0;
  for (const s of skills) {
    const score = words(s.title).filter((w) => said.some((x) => same(w, x))).length;
    if (score > bestScore) {
      best = s;
      bestScore = score;
    }
  }
  return best;
}

export function routeOf(text: string, skills: Skill[]): Route {
  const t = text.trim();
  if (!t || QUESTION.test(t) || !TEACH.test(t)) return { kind: "ask" };
  const skill = skillFor(t, skills);
  return skill ? { kind: "lesson", skill } : { kind: "no-lesson" };
}

const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/** The parent named in the text, as a whole word; undefined when no linked parent is named. */
export function namedParent(text: string, parents: Parent[]): Parent | undefined {
  return parents.find((p) => {
    const name = p.elderName.trim();
    if (!name) return false;
    // \b does not work for Tamil or Hindi letters, so non-Latin names match as plain text.
    if (/[^\x00-\x7f]/.test(name)) return text.includes(name);
    return new RegExp(`\\b${escape(name)}\\b`, "i").test(text);
  });
}
