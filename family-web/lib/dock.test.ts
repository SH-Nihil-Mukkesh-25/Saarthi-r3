import { describe, expect, it } from "vitest";
import { namedParent, routeOf, skillFor } from "./dock";
import type { Parent, Skill } from "./types";

const SKILLS: Skill[] = [
  { id: "settings.bluetooth_on", title: "Turn on Bluetooth" },
  { id: "whatsapp.video_call", title: "Make a WhatsApp video call" },
  { id: "youtube.play_bhajan", title: "Play a bhajan on YouTube" },
  { id: "display.brightness", title: "Make the screen brighter" },
];

const p = (familyId: string, elderName: string): Parent => ({ familyId, elderName, token: "t", caregiverName: "Kavya" });

describe("routeOf", () => {
  it("sends questions to ask", () => {
    expect(routeOf("Did she take her medicine today?", SKILLS)).toEqual({ kind: "ask" });
    expect(routeOf("What was learned this week?", SKILLS)).toEqual({ kind: "ask" });
    expect(routeOf("Any scam messages?", SKILLS)).toEqual({ kind: "ask" });
  });

  it("sends a teach request with a known lesson to lesson", () => {
    expect(routeOf("Teach Amma how to make a WhatsApp video call", SKILLS)).toEqual({ kind: "lesson", skill: SKILLS[1] });
    expect(routeOf("show her how to turn on bluetooth", SKILLS)).toEqual({ kind: "lesson", skill: SKILLS[0] });
    expect(routeOf("send a lesson on the screen brightness", SKILLS)).toEqual({ kind: "lesson", skill: SKILLS[3] });
  });

  it("asks a question even when it names a lesson", () => {
    expect(routeOf("Did she learn Bluetooth?", SKILLS)).toEqual({ kind: "ask" });
  });

  it("reports a teach request with no matching lesson", () => {
    expect(routeOf("teach her to book a train ticket", SKILLS)).toEqual({ kind: "no-lesson" });
  });

  it("understands Hindi and Tamil teach words", () => {
    expect(routeOf("अम्मा को bluetooth सिखाओ", SKILLS)).toEqual({ kind: "lesson", skill: SKILLS[0] });
    expect(routeOf("youtube bhajan கற்றுக்கொடு", SKILLS)).toEqual({ kind: "lesson", skill: SKILLS[2] });
  });

  it("never treats blank text as anything but ask", () => {
    expect(routeOf("   ", SKILLS)).toEqual({ kind: "ask" });
  });
});

describe("skillFor", () => {
  it("picks the lesson sharing the most words", () => {
    expect(skillFor("video call on whatsapp", SKILLS)?.id).toBe("whatsapp.video_call");
  });
  it("ignores filler words", () => {
    expect(skillFor("make the", SKILLS)).toBeNull();
  });
});

describe("namedParent", () => {
  const parents = [p("f1", "Lakshmi"), p("f2", "Raman")];
  it("finds the parent named in the text", () => {
    expect(namedParent("did raman take his tablet?", parents)?.familyId).toBe("f2");
  });
  it("does not match part of a word", () => {
    expect(namedParent("Ramanathan called", parents)).toBeUndefined();
  });
  it("returns undefined when nobody is named", () => {
    expect(namedParent("any scams today?", parents)).toBeUndefined();
  });
});
