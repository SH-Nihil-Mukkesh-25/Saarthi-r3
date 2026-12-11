// Same-origin proxy to the Saarthi backend. Only allowlisted caregiver routes pass
// (lib/proxy.ts); only the caregiver token and content type are forwarded, never cookies
// or an Authorization header. Streams pass through unbuffered (live alerts).
import { upstreamQuery, upstreamTarget } from "@/lib/proxy";

export const dynamic = "force-dynamic";

const API = process.env.SAARTHI_API_URL ?? "http://127.0.0.1:8000";
const MAX_BODY = 4096; // bytes
const TIMEOUT_MS = 15_000;

type Ctx = { params: Promise<{ path: string[] }> };

async function forward(req: Request, ctx: Ctx): Promise<Response> {
  const { path } = await ctx.params;
  const target = upstreamTarget(path, req.method);
  if (!target) return Response.json({ detail: "Not found" }, { status: 404 });

  const headers = new Headers();
  const token = req.headers.get("x-caregiver-token");
  if (token) headers.set("x-caregiver-token", token);
  let body: string | undefined;
  if (req.method === "POST" || req.method === "PUT") {
    const declared = Number(req.headers.get("content-length") ?? "0");
    if (declared > MAX_BODY) return Response.json({ detail: "Too large" }, { status: 413 });
    body = await req.text();
    if (new TextEncoder().encode(body).length > MAX_BODY) {
      return Response.json({ detail: "Too large" }, { status: 413 });
    }
    headers.set("content-type", "application/json");
  }

  const url = new URL(target + upstreamQuery(new URL(req.url).searchParams), API);
  let res: Response;
  try {
    const stream = target.endsWith("/stream");
    res = await fetch(url, {
      method: req.method,
      headers,
      body,
      cache: "no-store",
      // Never follow a redirect: it would carry the caregiver token to another place.
      redirect: "manual",
      signal: stream ? req.signal : AbortSignal.any([req.signal, AbortSignal.timeout(TIMEOUT_MS)]),
    });
  } catch {
    return Response.json({ detail: "Saarthi server is not reachable" }, { status: 502 });
  }
  if (res.status >= 300 && res.status < 400) {
    return Response.json({ detail: "Unexpected redirect" }, { status: 502 });
  }
  const out = new Headers({ "cache-control": "no-store" });
  const type = res.headers.get("content-type");
  if (type) out.set("content-type", type);
  if (type?.startsWith("text/event-stream")) out.set("x-accel-buffering", "no");
  return new Response(res.body, { status: res.status, headers: out });
}

export { forward as DELETE, forward as GET, forward as POST, forward as PUT };
