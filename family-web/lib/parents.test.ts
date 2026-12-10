import { describe, expect, it } from "vitest";
import { MAX_PARENTS, addParent, parseParents, removeParent, renameParent } from "./parents";

const kavya = { familyId: "fam_aaaaaaaaaaaa", token: "cg_kavya_token_1", elderName: "Amma", caregiverName: "Kavya" };
const appa = { familyId: "fam_bbbbbbbbbbbb", token: "cg_appa_token_22", elderName: "Appa", caregiverName: "Kavya" };

describe("parent store", () => {
  it("reads nothing from empty or broken storage", () => {
    expect(parseParents(null)).toEqual([]);
    expect(parseParents("not json")).toEqual([]);
    expect(parseParents('{"a":1}')).toEqual([]);
  });

  it("drops entries with a wrong shape or a token that is not a caregiver token", () => {
    const raw = JSON.stringify([kavya, { familyId: "x" }, { ...appa, token: "Bearer abc" }]);
    expect(parseParents(raw)).toEqual([kavya]);
  });

  it("adds a parent and replaces the same household instead of duplicating it", () => {
    const one = addParent([], kavya);
    const again = addParent(one, { ...kavya, token: "cg_new_token_333" });
    expect(again).toHaveLength(1);
    expect(again[0].token).toBe("cg_new_token_333");
    expect(addParent(again, appa).map((p) => p.elderName)).toEqual(["Amma", "Appa"]);
  });

  it("never mutates the list it was given", () => {
    const list = [kavya];
    addParent(list, appa);
    removeParent(list, kavya.familyId);
    expect(list).toEqual([kavya]);
  });

  it("caps how many parents one browser holds", () => {
    let list: typeof kavya[] = [];
    for (let i = 0; i < MAX_PARENTS + 3; i++) {
      list = addParent(list, { ...kavya, familyId: `fam_${String(i).padStart(12, "0")}` });
    }
    expect(list).toHaveLength(MAX_PARENTS);
  });

  it("removes and renames by household", () => {
    const list = [kavya, appa];
    expect(removeParent(list, kavya.familyId)).toEqual([appa]);
    expect(renameParent(list, appa.familyId, "Appa Sundar")[1].elderName).toBe("Appa Sundar");
    expect(renameParent(list, appa.familyId, "   ")[1].elderName).toBe("Appa");
  });
});
