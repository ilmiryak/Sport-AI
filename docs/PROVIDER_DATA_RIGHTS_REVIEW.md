# Provider data rights and real-payload review

Checked 9 December 2026. This is an engineering review of published provider documents, not legal advice.

## SportAPI.ai — football and NHL

Published terms: https://sportapi.ai/terms

- Section 4 permits use of data in the customer's own websites, apps, analysis and products.
- The terms prohibit reselling, sublicensing or redistributing the raw feed as a competing data feed/API.
- The terms reviewed do not expressly grant or describe long-term retention of a historical database.
- The docs show the required fields used by the normalizers: football fixture `id`, `kickoff_utc`, `status`, `home_score`, `away_score`, `home_team`, `away_team`; hockey game `id`, `start`, `status`, `home.score`, `away.score`, `home.name`, `away.name`.
- Documented final statuses match the allowlists: football `FT/AET/PENS`; NHL `FT/AOT/AP`.

Decision: do not treat the terms as a confirmed long-term historical-storage licence. Ask SportAPI.ai in writing whether normalized factual match results obtained through the API may be retained indefinitely in a private D1 database for model training, analytics and possible commercial use. Do not store raw payloads, logos, images or other protected creative material.

Sources:
- https://sportapi.ai/terms
- https://sportapi.ai/docs

## SportStatsAPI — KHL

Published terms: https://sportstatsapi.com/legal/terms/

- Sections 8–9 expressly permit caching API answers and keeping a historical database of factual sports records, with no fixed deletion deadline, subject to law and third-party rights.
- Free API is non-commercial only. Commercial products using the data, including products earning money through ads, subscriptions or sponsorship, require a paid plan or pay-per-call.
- If showing data from the Free plan, the app must visibly show the credit link `Data: SportStatsAPI` linking to https://sportstatsapi.com.
- Section 10 prohibits reselling/redistributing the raw feed, competing APIs and bulk database products. Showing data within the user's own product is not redistribution.
- Section 12 says source-specific licence/attribution conditions remain applicable. The response may include `meta.sources`; preserve and honour any required source credit.
- Section 15 states that from 1 January 2027 the Free plan is limited to 30 requests/day for the whole account, matches from 3 days back to 3 days ahead, and no live scores. Until 31 December 2026 the published limit is 100 requests/day.
- The Worker cron remains every 30 minutes, but the feature branch runs the scheduled KHL request only when the UTC minute is `00`. A shared KV one-hour cooldown check also applies to manual `/admin/refresh` calls, and failed attempts are recorded. This prevents ordinary repeated sequential manual refreshes, but KV is not an atomic lock: simultaneous overlapping requests could still race. The KHL date window is limited to today through three days ahead, matching the published Free-plan forward range. These changes are feature-branch only and have not been deployed.

Decision:
- Historical storage of factual KHL results is expressly permitted under the published terms, but commercial use requires a paid plan/pay-per-call.
- Do not enable the archive for a commercial product on the Free plan.
- Feature-branch implementation: KHL polling once per UTC hour, date window today through +3 days. Global 30-minute cron is unchanged. The production Worker remains unchanged.

Sources:
- https://sportstatsapi.com/legal/terms/
- https://sportstatsapi.com/docs/api/hockey-matches/

## Real final-payload validation

Documentation examples and schemas confirm field names and status vocabularies, but they are not captured final-result payloads from the project's authenticated accounts.

Current polling windows:
- Football: today and tomorrow (2 provider calls per refresh).
- NHL: today and tomorrow (2 provider calls per refresh).
- KHL: today through three days ahead (1 provider call per hourly refresh in the feature branch).

The archive hook sees only events already present in those existing responses. It does not backfill older days. A match whose final result is published only after it falls outside the query window may be missed.

Before production archive writes are enabled:
1. Capture one actual final football response, one NHL final response and one KHL final response through the existing Worker/provider connection, without exposing API keys or raw payloads publicly.
2. Confirm UTC time, provider ID, final status, participants and final scores against the provider's result page.
3. Confirm KHL `status_code`/raw `status` and the score fields from a real response.
4. Check for late corrections and define a bounded correction/reconciliation policy.
5. Confirm SportAPI.ai historical retention permission in writing.
6. Resolve SportStatsAPI plan/quota and attribution requirements for the intended product use.

Until these checks are complete, keep `D1_ARCHIVE_ENABLED` off. No production Worker, cron, provider polling or D1 write setting is changed by this review.
