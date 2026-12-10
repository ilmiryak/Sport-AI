# SPORT MASTER AI — data backend

Cloudflare Worker that exposes normalized sports snapshots and refreshes providers on a schedule.

## Endpoints

- `GET /health` — service status and storage configuration.
- `GET /v1/events?sport=football`
- `GET /v1/events?sport=tennis`
- `GET /v1/events?sport=hockey`

The response shape matches the Android app's `FeedResult` / `SportEvent` fields: `events`, `source`, `updatedAt`, `message`. When an exact team-name pair and start-time match is found, an event may also contain `betBoomOdds` from API-Sport.ru.

## Provider schedule and quota protection

A Cron Trigger runs every 30 minutes.
- SportAPI.ai: football fixtures for UTC today and tomorrow; NHL games for UTC today and tomorrow (four calls per run, at most 192/day).
- Live Tennis API: alternates live and upcoming match lists (one call per run, at most 48/day). This is intentionally conservative against the FREE plan's 100-call daily cap; each status is refreshed about hourly.
- API-Sport.ru BetBoom odds: three calls (football, ice hockey, tennis) every two hours, at most 36/day. The Worker requests only BetBoom odds for today and tomorrow, caches them in KV, and attaches odds only when both teams and kickoff time match an existing event. This uses the separate 100-calls/day trial quota without spending it on every Android refresh.
- Snapshots are kept in KV for up to six hours. Failed provider calls do not erase the last known tennis snapshot.

No provider key belongs in Android or source control. Add keys with Wrangler secrets only.

## Configure and deploy

1. Create a Cloudflare account and install Node.js 20+ on the development computer.
2. In Cloudflare Workers & Pages, create a KV namespace named `SPORT_DATA`.
3. Put its namespace ID in `wrangler.toml` using the commented binding example.
4. From this folder run `npm install`.
5. Add secrets:
   - `npx wrangler secret put SPORTAPI_KEY`
   - `npx wrangler secret put LIVETENNISAPI_KEY`
   - `npx wrangler secret put APISPORT_API_KEY` (API-Sport.ru key; keep it in Cloudflare secrets only)
6. Run `npm test`.
7. Deploy with `npx wrangler deploy`.
8. Check `/health`, then `/v1/events?sport=football`.

Until KV and provider secrets are configured, the Worker is not ready to serve live snapshots. Do not configure production secrets in GitHub files or Android resources.

## Notes

- Cron cadence and endpoint selection deliberately protect free quotas; do not increase polling frequency without recalculating the monthly and daily limits.
- Tennis free access does not provide general historical results. This worker is for current-state fixtures/live data, not a training archive.
- SportAPI.ai and Live Tennis API data can be incomplete or delayed. Source and freshness are returned with every snapshot.
- The worker returns normalized event fields only; it is not intended to republish either provider's raw feed.
