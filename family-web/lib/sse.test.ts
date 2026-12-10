import { describe, expect, it } from "vitest";
import { parseFrames } from "./sse";

describe("event stream frames", () => {
  it("reads companion events and keeps a partial frame for later", () => {
    const text =
      ": connected\n\n" +
      'event: companion\ndata: {"id":"1","kind":"dose_taken","ts":"t","severity":"info","summary_key":"a.b","params":{}}\n\n' +
      ": heartbeat\n\n" +
      "event: companion\ndata: {\"id\":\"2\"";
    const { events, rest } = parseFrames(text);
    expect(events.map((e) => e.id)).toEqual(["1"]);
    expect(rest).toBe('event: companion\ndata: {"id":"2"');
  });

  it("skips a broken frame", () => {
    expect(parseFrames("data: {nope\n\n").events).toEqual([]);
  });
});
