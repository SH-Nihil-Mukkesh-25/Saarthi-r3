// Live family events. EventSource cannot send the caregiver token header, so this reads the
// proxied text/event-stream with fetch and parses "event: companion" frames itself.
import { familyPath } from "./api";
import type { FamilyEvent, Parent } from "./types";

/** A frame longer than this is not one of ours; the buffer is dropped rather than grown. */
const MAX_BUFFER = 64 * 1024;

export function parseFrames(buffer: string): { events: FamilyEvent[]; rest: string } {
  const frames = buffer.replace(/\r\n?/g, "\n").split("\n\n");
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
  return { events, rest: rest.length > MAX_BUFFER ? "" : rest };
}

const RETRY_MIN_MS = 2000;
const RETRY_MAX_MS = 60_000;

function pause(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    const t = setTimeout(resolve, ms);
    signal.addEventListener("abort", () => {
      clearTimeout(t);
      resolve();
    }, { once: true });
  });
}

/**
 * Follows the household's live events until [signal] aborts. Reconnects with backoff; stops for
 * good on 403/404 (link gone). [onReconnect] runs after a reconnect so the caller can refetch
 * history and fill the gap.
 */
export function followEvents(
  parent: Parent,
  onEvent: (e: FamilyEvent) => void,
  signal: AbortSignal,
  onReconnect?: () => void,
): void {
  const run = async () => {
    let wait = RETRY_MIN_MS;
    let first = true;
    while (!signal.aborted) {
      try {
        const res = await fetch(`/api/${familyPath(parent, "stream")}`, {
          headers: { "x-caregiver-token": parent.token },
          signal,
        });
        if (res.status === 403 || res.status === 404) return;
        if (res.ok && res.body) {
          if (!first) onReconnect?.();
          first = false;
          wait = RETRY_MIN_MS;
          const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
          let buffer = "";
          for (;;) {
            const { value, done } = await reader.read();
            if (done) break;
            const parsed = parseFrames(buffer + value);
            buffer = parsed.rest;
            parsed.events.forEach(onEvent);
          }
        }
      } catch {
        if (signal.aborted) return;
      }
      await pause(wait, signal);
      wait = Math.min(RETRY_MAX_MS, wait * 2);
    }
  };
  void run();
}
