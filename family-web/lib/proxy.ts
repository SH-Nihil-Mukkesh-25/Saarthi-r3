// Which backend routes the website may reach through its same-origin proxy. An allowlist:
// only the caregiver routes of one household (caregiver-token auth) and the pairing claim.
// Phone-only routes (device auth), admin pages and anything unknown are refused here.

const FAMILY_ID = /^(?!pair$|poke$|phone$|reminders$)[A-Za-z0-9_-]{1,64}$/;

const GET_ROUTES = new Set(["day", "brief", "events", "stream", "skills", "tasks", "members", "letters", "nudges"]);
const POST_ROUTES = new Set(["remind-now", "profile", "tasks", "ask", "contact-number", "leave"]);

export function upstreamTarget(path: readonly string[], method: string): string | null {
  if (path.length === 3 && path[0] === "family" && path[1] === "pair" && path[2] === "claim") {
    return method === "POST" ? "/v1/family/pair/claim" : null;
  }
  if (path.length !== 3 || path[0] !== "family" || !FAMILY_ID.test(path[1])) return null;
  const allowed = method === "GET" ? GET_ROUTES : method === "POST" ? POST_ROUTES : null;
  if (!allowed?.has(path[2])) return null;
  return `/v1/family/${path[1]}/${path[2]}`;
}

const QUERY_RULES: Record<string, RegExp> = {
  lang: /^(en|ta|hi)$/,
  limit: /^\d{1,3}$/,
  since: /^[0-9T:.+\-Z]{10,40}$/,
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
