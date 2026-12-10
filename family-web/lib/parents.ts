// Parents this browser has paired with, kept in localStorage. Pure helpers: every one returns
// a new list and never changes the one it was given.
import type { Parent } from "./types";

export const STORE_KEY = "saarthi.family.parents.v1";
export const MAX_PARENTS = 8;

const FAMILY_ID = /^[A-Za-z0-9_-]{1,64}$/;
const TOKEN = /^cg_[A-Za-z0-9_-]{10,80}$/;

function isParent(value: unknown): value is Parent {
  if (typeof value !== "object" || value === null) return false;
  const v = value as Record<string, unknown>;
  return (
    typeof v.familyId === "string" &&
    FAMILY_ID.test(v.familyId) &&
    typeof v.token === "string" &&
    TOKEN.test(v.token) &&
    typeof v.elderName === "string" &&
    typeof v.caregiverName === "string"
  );
}

export function parseParents(raw: string | null): Parent[] {
  if (!raw) return [];
  try {
    const data: unknown = JSON.parse(raw);
    return Array.isArray(data) ? data.filter(isParent).slice(0, MAX_PARENTS) : [];
  } catch {
    return [];
  }
}

export function addParent(list: readonly Parent[], parent: Parent): Parent[] {
  const others = list.filter((p) => p.familyId !== parent.familyId);
  const at = list.findIndex((p) => p.familyId === parent.familyId);
  const next = at >= 0 ? [...others.slice(0, at), parent, ...others.slice(at)] : [...others, parent];
  return next.slice(-MAX_PARENTS);
}

export function removeParent(list: readonly Parent[], familyId: string): Parent[] {
  return list.filter((p) => p.familyId !== familyId);
}

export function renameParent(list: readonly Parent[], familyId: string, elderName: string): Parent[] {
  const name = elderName.trim();
  if (!name) return [...list];
  return list.map((p) => (p.familyId === familyId ? { ...p, elderName: name.slice(0, 40) } : p));
}
