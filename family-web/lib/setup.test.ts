import { describe, expect, it } from "vitest";
import { setupProgress, type Setup } from "./setup";

const none: Setup = {
  steps: { accessibility: false, overlay: false, mic: false, notifications: false, voice_test: false },
  updated_at: null,
};

describe("setupProgress", () => {
  it("counts nothing before the phone reports", () => {
    expect(setupProgress(none)).toEqual({ done: 0, total: 5, reported: false });
  });
  it("counts the steps that are done", () => {
    const some: Setup = { steps: { ...none.steps, accessibility: true, mic: true }, updated_at: "2026-12-11T10:00:00+00:00" };
    expect(setupProgress(some)).toEqual({ done: 2, total: 5, reported: true });
  });
});
