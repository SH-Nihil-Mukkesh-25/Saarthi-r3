# Saarthi for Family (website)

The family's view of a parent's day, modelled on Maga's family site, in Saarthi's palette
(warm ivory, terracotta, muted peach, sage green, charcoal, deep brown).

It shows only what the Saarthi backend already shares with family: dose rings, derived events
(doses, scam warnings, health warnings, lessons), the template brief, daily letters and nudges
with their evidence. It never shows messages, transcripts or screens.

## Pages

| Page | What |
|---|---|
| `/` | One card per linked parent: rings, status, brief, day arc, top nudge |
| `/today`, `/parent/[id]` | The full day: status sentence, rings, brief, day arc, nudges ("Why?"), Remind now, today's events |
| `/medicines` | Today's doses and Remind now. Adding a medicine from here is not built yet (tracker E04). |
| `/alerts` | Every event, live (server-sent events through the proxy) |
| `/lessons` | Send a lesson; the parent says yes or no on the phone |
| `/ask` | Questions answered only from the day's records, with the rows cited |
| `/letters` | One stored letter per finished day |
| `/settings` | Your name, relation and language; who else follows this parent; stop following |
| `/pair` | Link a parent with the 6-digit code (or `?code=` from the QR) |

The sidebar lists every parent this browser has linked (the parent switcher). Links live in
this browser's localStorage only.

## How it talks to the backend

The browser calls only this site's `/api/*`. `app/api/[...path]/route.ts` forwards allowlisted
caregiver routes (`lib/proxy.ts`) to `SAARTHI_API_URL` with the caregiver token and nothing else.
Phone-only routes (device auth), admin pages and unknown paths get 404 from the proxy.

## Run

```bash
cp .env.example .env.local   # set SAARTHI_API_URL
npm install
npm run dev                  # http://localhost:3000
npm test && npm run lint && npm run typecheck && npm run build
```

## Known limits

- English interface; the brief, letters and nudges come in the family member's language.
- The pairing claim goes through the proxy, so the backend's per-client claim limit sees the
  proxy's address for every family member. Run the backend behind a proxy that passes the
  real client address before exposing the site publicly.
