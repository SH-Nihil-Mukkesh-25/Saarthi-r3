// Which backend routes the website may reach through its same-origin proxy. An allowlist:
// only the caregiver routes of one household (caregiver-token auth) and the pairing claim.
// Phone-only routes (device auth), admin pages and anything unknown are refused here.

const FAMILY_ID = /^(?!pair$|poke$|phone$|reminders$)[A-Za-z0-9_-]{1,64}$/;

const GET_ROUTES = new Set([
  "day", "brief", "events", "stream", "skills", "tasks", "members", "letters", "nudges",
  "memory", "context-traces", "experts", "setup",
]);
const POST_ROUTES = new Set(["remind-now", "profile", "tasks", "ask", "contact-number", "leave", "medicine"]);
// Maga port M1/M2: the memory graph, and hiding one fact ("personal:12" or "household:3").
const FACT_ID = /^(personal|household):\d{1,12}$/;
// Maga port M4: one lesson pack by name; PUT turns it on or off; POST draft is the Expert Maker.
const PACK = /^[a-z][a-z0-9_]{1,30}$/;

function packTarget(base: string, name: string, method: string): string | null {
  if (method === "POST") return name === "draft" ? `${base}/experts/draft` : null;
  if ((method === "GET" || method === "PUT") && PACK.test(name) && name !== "draft") return `${base}/experts/${name}`;
  return null;
}

function familyTarget(path: readonly string[], method: string): string | null {
  const base = `/v1/family/${path[1]}`;
  if (path.length === 4 && path[2] === "memory") {
    if (method === "GET" && path[3] === "graph") return `${base}/memory/graph`;
    if (method === "DELETE" && FACT_ID.test(path[3])) return `${base}/memory/${path[3]}`;
    return null;
  }
  if (path.length === 4 && path[2] === "experts") return packTarget(base, path[3], method);
  if (path.length !== 3) return null;
  const allowed = method === "GET" ? GET_ROUTES : method === "POST" ? POST_ROUTES : null;
  return allowed?.has(path[2]) ? `${base}/${path[2]}` : null;
}

export function upstreamTarget(path: readonly string[], method: string): string | null {
  if (path.length === 3 && path[0] === "family" && path[1] === "pair" && path[2] === "claim") {
    return method === "POST" ? "/v1/family/pair/claim" : null;
  }
  if (path.length < 3 || path[0] !== "family" || !FAMILY_ID.test(path[1])) return null;
  return familyTarget(path, method);
}

const QUERY_RULES: Record<string, RegExp> = {
  lang: /^(en|ta|hi)$/,
  limit: /^\d{1,3}$/,
  since: /^[0-9T:.+\-Z]{10,40}$/,
  before: /^[0-9T:.+\-Z]{10,40}$/,
  kind: /^(person|doctor|medication|condition|place|routine|preference|fact)$/,
  q: /^[^<>\u0000-\u001f\u007f]{1,120}$/,
};

/** Only known query parameters with valid values travel upstream. */
export function upstreamQuery(params: URLSearchParams): string {
  const out = new URLSearchParams();
  for (const [key, rule] of Object.entries(QUERY_RULES)) {
    const value = params.get(key);
    if (value !== null && rule.test(value)) out.set(key, value);
  }
  const text = out.toString();
  return text ? `?${text}` : "";
}
