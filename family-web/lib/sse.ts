// Live family events. EventSource cannot send the caregiver token header, so this reads the
// proxied text/event-stream with fetch and parses "event: companion" frames itself.
import { familyPath } from "./api";
import type { FamilyEvent, Parent } from "./types";

export function parseFrames(buffer: string): { events: FamilyEvent[]; rest: string } {
  const frames = buffer.split("\n\n");
  const rest = frames.pop() ?? "";
  const events: FamilyEvent[] = [];
  for (const frame of frames) {
    const data = frame
      .split("\n")
      .filter((line) => line.startsWith("data:"))
      .map((line) => line.slice(5).trim())
      .join("");
    if (!data) continue;
    try {
      events.push(JSON.parse(data) as FamilyEvent);
    } catch {
      // A broken frame is skipped; the next history load fills any gap.
    }
  }
  return { events, rest };
}

const RETRY_MS = 5000;

export function followEvents(parent: Parent, onEvent: (e: FamilyEvent) => void, signal: AbortSignal): void {
  const run = async () => {
    while (!signal.aborted) {
      try {
        const res = await fetch(`/api/${familyPath(parent, "stream")}`, {
          headers: { "x-caregiver-token": parent.token },
          signal,
        });
        if (res.status === 403 || !res.body) return;
        const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
        let buffer = "";
        for (;;) {
          const { value, done } = await reader.read();
          if (done) break;
          const parsed = parseFrames(buffer + value);
          buffer = parsed.rest;
          parsed.events.forEach(onEvent);
        }
      } catch {
        if (signal.aborted) return;
      }
      await new Promise((r) => setTimeout(r, RETRY_MS));
    }
  };
  void run();
}
