# Historical match data — implementation plan

## Current state (2026-12-08)

The Worker stores short-lived current-event snapshots in Cloudflare KV. Snapshot writes use a six-hour TTL. The scheduled job refreshes fixtures/live lists every 30 minutes. This is a current-feed cache, not a durable results archive.

Provider-specific completion rules are documented in `docs/PROVIDER_COMPLETION_RULES.md`; they are intentionally kept separate because each provider uses different status and score semantics:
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

### Phase 1 — provider contract and data-quality checks (documentation and basic status tests completed)
- Provider-specific status rules and automated allowlist tests are in `docs/PROVIDER_COMPLETION_RULES.md` and `backend/worker/src/index.test.js`.
- SportStatsAPI OpenAPI confirms KHL normalized final codes `final`, `final_overtime`, and `final_penalties`; raw `Finished` is also accepted.
- Live Tennis API documents `sets` (sets won), `games` (per-set game counts), and a separate `outcome`. The current Worker normalizer still exposes only a simplified first-set/sets-won pair, so the complete score must be retained and validated before tennis archive ingestion.
- Current tests use representative fixture objects, not a verified captured final-match payload from each provider. Do not claim real-payload validation is complete.
- No provider polling, cron, KV behavior, or archive writes were changed.

### Phase 2 — D1 archive foundation (schema drafted; database not provisioned)
- Initial SQLite migration is drafted at `backend/worker/migrations/0001_create_matches.sql`.
- The migration defines normalized match fields, a unique provider-event constraint, and lookup indexes; it stores no raw provider payloads.
- SQL syntax and primary/unique-key behavior were checked locally with SQLite.
- D1 database creation, Worker binding, repository/upsert code, and repository tests are not yet implemented.
- Do not enable archive writes until Phase 1 remaining blockers are cleared.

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

KHL final status codes and the Live Tennis score schema are confirmed from provider documentation. A strict tennis archive score-shape validator and KHL status-code tests have been added, but they are not yet wired into ingestion. Remaining blockers before archive ingestion: inspect representative real final-result payloads (especially tennis outcomes and score arrays), verify provider retention/training rights, then implement and test idempotent D1 upserts. The D1 schema migration is drafted only; no D1 database/binding exists and archive writes remain disabled.

### Phase 2 implementation progress — isolated foundation prepared

- Added `backend/worker/src/archive.js` with provider-specific final-status gates, UTC/participant/score validation, full tennis score retention, deterministic identity fallback, and a D1 batch upsert using `ON CONFLICT(match_id) DO UPDATE`. It accepts both internal sport keys and the Russian sport labels currently emitted by the live feed.
- Added `backend/worker/src/archive.test.js` covering accepted/rejected statuses, incomplete scores, tennis score/outcome preservation, fallback identity, and repository batching.
- The archive repository is intentionally not imported by the production Worker entry point and is not called by cron or refresh handlers.
- The existing migration remains unchanged and is not applied to any live database.
- These tests use a mocked D1 binding. They verify application logic and SQL upsert intent, not Cloudflare D1 runtime behavior.
- Remaining before production: provision a real D1 database, apply the migration, run an integration test against that database, capture/validate real final provider records, and verify provider retention/training rights. Cloudflare account access is not available in this workflow, so database creation/binding and live D1 verification are not claimed complete.
