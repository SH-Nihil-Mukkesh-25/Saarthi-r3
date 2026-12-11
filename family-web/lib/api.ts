// Browser-side calls. Everything goes to this site's own /api proxy with the caregiver token
// of the chosen parent; the browser never talks to the backend directly.
import type { Parent } from "./types";

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    /** The backend's own short reason, when it sent one (e.g. "Memory sharing is off"). */
    readonly detail: string | null = null,
  ) {
    super(message);
  }
}

async function detailOf(res: Response): Promise<string | null> {
  try {
    const body = (await res.json()) as { detail?: unknown };
    return typeof body.detail === "string" ? body.detail : null;
  } catch {
    return null;
  }
}

const FRIENDLY: Record<number, string> = {
  403: "This link to your parent is no longer active. Pair again from their phone.",
  409: "That cannot be done right now.",
  429: "Too many tries. Please wait a few minutes.",
  502: "Saarthi's server is not reachable right now.",
};

export async function api<T>(
  parent: Parent | null,
  path: string,
  init: { method?: "GET" | "POST" | "PUT" | "DELETE"; body?: unknown; signal?: AbortSignal } = {},
): Promise<T> {
  const headers: Record<string, string> = {};
  if (parent) headers["x-caregiver-token"] = parent.token;
  if (init.body !== undefined) headers["content-type"] = "application/json";
  const res = await fetch(`/api/${path}`, {
    method: init.method ?? "GET",
    headers,
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
    cache: "no-store",
    signal: init.signal,
  });
  if (!res.ok) {
    const friendly = FRIENDLY[res.status] ?? "Something went wrong. Please try again.";
    throw new ApiError(res.status, friendly, await detailOf(res));
  }
  return (await res.json()) as T;
}

export const familyPath = (parent: Parent, route: string, query = "") =>
  `family/${encodeURIComponent(parent.familyId)}/${route}${query}`;
