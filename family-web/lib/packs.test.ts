import { describe, expect, it } from "vitest";
import { inLang, lessonsAndTips, ruleLines, type PackSkill } from "./packs";

const T = { en: "YouTube", ta: "யூடியூப்", hi: "यूट्यूब" };

describe("lesson pack helpers", () => {
  it("picks the family member's language, English otherwise", () => {
    expect(inLang(T, "ta")).toBe("யூடியூப்");
    expect(inLang(T, "hi")).toBe("यूट्यूब");
    expect(inLang(T, "fr")).toBe("YouTube");
    expect(inLang(T, null)).toBe("YouTube");
  });

  it("splits never-rules by line, drops blanks, caps at eight", () => {
    expect(ruleLines(" a \n\n b\n")).toEqual(["a", "b"]);
    expect(ruleLines(Array.from({ length: 12 }, (_, i) => `r${i}`).join("\n"))).toHaveLength(8);
  });

  it("separates guided lessons from spoken tips", () => {
    const skills: PackSkill[] = [
      { id: "a", title: T, recipe: "yt.search", tips: null },
      { id: "b", title: T, recipe: null, tips: { en: ["x"], ta: ["x"], hi: ["x"] } },
    ];
    const { lessons, tips } = lessonsAndTips(skills);
    expect(lessons.map((s) => s.id)).toEqual(["a"]);
    expect(tips.map((s) => s.id)).toEqual(["b"]);
  });
});
