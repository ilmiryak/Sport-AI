# Historical match data — implementation plan

## Current state

The Worker stores short-lived current-event snapshots in Cloudflare KV with a six-hour TTL. The scheduled job refreshes fixtures/live lists every 30 minutes. This is a current-feed cache, not a durable results archive.

Provider-specific completion rules are documented in `docs/PROVIDER_COMPLETION_RULES.md`:
- SportAPI.ai supplies football and NHL events.
- SportStatsAPI supplies the KHL rolling seven-day window.
- Live Tennis API free access is limited to live/upcoming lists; completed-match history is not included in the normal free tier.

## Goal

Build a durable, normalized match-results archive for later statistics, model training and time-separated backtesting, without disrupting the current feed or exceeding provider quotas.

## Required safeguards

1. Keep the existing KV snapshots and current API response shape unchanged.
2. Do not increase the 30-minute cron frequency or add provider calls solely for archiving.
3. Do not archive an event as final based only on a non-empty score. Verify provider-specific final-status values and score semantics.
4. Preserve provider event IDs when present. For providers without IDs, use a deterministic key based on sport, competition, UTC start time and participant names; detect collisions before production use.
5. Store normalized fields only, with source attribution and ingestion/update timestamps. Do not store or republish raw provider payloads.
6. Make archive writes idempotent.
7. Keep API keys in Worker secrets. Never expose them to Android or logs.
8. Respect provider terms for caching, retention and model training. Do not assume the free tennis feed grants rights to build a deep historical dataset.

## Proposed storage

Use Cloudflare D1 (SQLite) for durable structured records; keep KV for the fast, expiring current-feed cache.

Initial table: `matches`, with normalized event identity, participants, result, source, timestamps and quality flags. Indexes support sport/date, sport/completion date and provider identity lookups.

## Delivery phases

### Phase 1 — provider contract and data-quality checks

- Provider-specific status rules and automated allowlist tests are documented.
- SportStatsAPI documents KHL normalized final codes `final`, `final_overtime`, and `final_penalties`; raw `Finished` is also accepted.
- Live Tennis API documents `sets`, `games`, and a separate `outcome`. The current Worker feed still exposes only simplified score fields, so full score validation is required before tennis archive ingestion.
- Tests use representative fixtures, not verified captured final-result payloads from every provider. Real-payload validation remains open.
- No provider polling, cron or KV behavior was changed.

### Phase 2 — D1 archive foundation

- Cloudflare D1 database `sport-master-ai-db` was created.
- The `matches` table and required indexes were verified in Cloudflare SQL Console.
- `backend/worker/src/archive.js` contains provider-specific final-status gates, UTC/participant/score validation, full tennis score retention, deterministic identity fallback and idempotent D1 batch upsert.
- `backend/worker/src/archive.test.js` covers status gates, incomplete results, tennis outcomes, fallback identity and mocked repository batching.
- The main feature-branch `wrangler.toml` contains the D1 binding `DB`. This configuration is not deployed to production.
- A separate read-only smoke Worker and Wrangler config were added. It queries only whether the `matches` table exists; it does not write data, call sports APIs, use KV or schedule cron.
- A dedicated PR workflow deploys only that separate smoke Worker. Real D1 connectivity is not yet confirmed until the workflow succeeds and its endpoint returns `d1: connected` and `matches_table: present`.
- Archive ingestion remains disconnected from the production Worker entry point.

### Phase 3 — controlled ingestion

- Archive only verified completed events already present in fetched responses.
- Update existing records when a provider corrects a final score.
- Track first/last seen timestamps and quality flags.
- Add an archive health endpoint without exposing raw provider data.

### Phase 4 — validation and backtesting readiness

- Compare archived samples with provider match pages/results.
- Measure coverage by sport, league and date; report gaps.
- Prevent leakage by splitting training and testing chronologically.
- Only after validation, design probabilities and backtesting.

## Acceptance criteria

- Existing live/upcoming endpoints and cron schedule continue to work unchanged.
- Repeated ingestion produces no duplicate matches.
- Only provider-verified final events are marked completed.
- Corrected scores update the same archived record.
- Tests cover duplicate handling, incomplete results, status mapping and provider failures.
- Archive freshness and coverage can be inspected without reading raw provider responses.

## Current decision

The D1 schema is provisioned and its table/indexes are verified. The binding exists only in the feature branch. A separate read-only smoke Worker is prepared for the real connection check. Do not merge the PR or enable archive writes until the smoke check succeeds, real final provider payloads are validated, and provider retention/training rights are reviewed.
