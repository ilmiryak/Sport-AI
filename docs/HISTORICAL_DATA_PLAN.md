# Historical match data — implementation plan

## Current state (2026-12-08)

The Worker stores short-lived current-event snapshots in Cloudflare KV. Snapshot writes use a six-hour TTL. The scheduled job refreshes fixtures/live lists every 30 minutes. This is a current-feed cache, not a durable results archive.

The current provider integrations do not yet provide a verified, common completion-status contract:
- SportAPI.ai supplies football and NHL events.
- SportStatsAPI supplies the KHL rolling seven-day window.
- Live Tennis API free access is limited to live/upcoming lists; its general completed-match history is not included in the normal free tier.

## Goal

Build a durable, normalized match-results archive for later statistics, model training and time-separated backtesting, without disrupting the current feed or exceeding provider quotas.

## Required safeguards

1. Keep the existing KV snapshots and current API response shape unchanged.
2. Do not increase the 30-minute cron frequency or add provider calls solely for archiving.
3. Do not archive an event as final based only on a non-empty score. First verify each provider's final-status values and score semantics.
4. Preserve provider event IDs when present. For providers without IDs, use a deterministic key based on sport, competition, UTC start time and participant names; detect collisions before production use.
5. Store normalized fields only, with source attribution and ingestion/update timestamps. Do not store or republish raw provider payloads.
6. Make archive writes idempotent: repeated cron runs update the same event rather than creating duplicates.
7. Keep API keys in Worker secrets. Never expose them to Android or logs.
8. Respect each provider's terms for caching, retention and use in model training. In particular, do not assume the free tennis feed grants a right to build a deep historical dataset.

## Proposed storage

Use Cloudflare D1 (SQLite) for durable structured records; keep KV for the fast, expiring current-feed cache.

Initial table:
- `matches`: stable primary key, sport, league, start_time_utc, home_name, away_name, home_score, away_score, status, source, provider_event_id, first_seen_at, last_seen_at, completed_at, data_quality_flags.

Add indexes for (sport, start_time_utc), (sport, completed_at), and (source, provider_event_id).

## Delivery phases

### Phase 1 — provider contract and data-quality checks
- Confirm final-status values and score fields for football, NHL, KHL and tennis from provider documentation/sample responses.
- Add tests for final, live, postponed, cancelled and incomplete events.
- Define duplicate, missing-score, invalid-time and participant-name checks.
- Do not change production polling or writes yet.

### Phase 2 — D1 archive foundation
- Create the D1 database and configure a Worker binding.
- Add schema migrations and repository tests.
- Add idempotent upsert logic behind a feature flag or disabled-by-default binding check.
- Keep existing KV feed behavior unchanged.

### Phase 3 — controlled ingestion
- Archive only verified completed events already present in fetched responses.
- Update existing records when a provider corrects a final score.
- Track first/last seen timestamps and quality flags.
- Add an archive health endpoint with counts and freshness, without exposing raw provider data.

### Phase 4 — validation and backtesting readiness
- Compare archived samples with provider match pages/results.
- Measure coverage by sport, league and date; report gaps.
- Prevent leakage by splitting training and testing chronologically.
- Only after validation, design probabilities and backtesting.

## Acceptance criteria

- Existing live/upcoming event endpoints and cron schedule continue to work unchanged.
- Repeated ingestion produces no duplicate matches.
- Only provider-verified final events are marked completed.
- Corrected scores update the same archived record.
- Tests cover duplicate handling, incomplete results, status mapping and provider failures.
- Archive freshness and coverage can be inspected without reading raw provider responses.

## Current decision

Start with Phase 1. Do not deploy D1-dependent code until the D1 database exists and the provider completion-status contracts are verified.