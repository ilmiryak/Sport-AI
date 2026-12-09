# Provider completion-status rules

Checked against provider documentation on 2026-12-08. These are ingestion rules for the future archive, not changes to the live feed.

## SportAPI.ai — football

Documented fixture statuses:
- Final candidates: `FT`, `AET`, `PENS`.
- Not final: `Scheduled`, `LIVE`, `Postponed`, `Cancelled`, `Suspended`.
- Require both team names, a valid UTC start time, and non-null numeric home/away scores before accepting a result.
- Preserve the provider's final status so regulation / extra-time / penalties are not conflated.

Source: https://sportapi.ai/docs

## SportAPI.ai — NHL

Documented game statuses:
- Final candidates: `FT`, `AOT`, `AP`.
- Live: `P1`, `P2`, `P3`, `OT`, `PT`, `BT`.
- Not final: `NS`, `POST`, `CANC`, `SUSP`, `ABD`.
- Require both team names, valid UTC start time, and both final scores.
- Preserve `decision` (REG / OT / SO) and period/shootout details if available. The normalized feed currently does not retain these extra fields; do not infer them from the final score.

Source: https://sportapi.ai/docs

## SportStatsAPI — KHL

Documented raw status examples/filter vocabulary:
- Finished candidate: raw `status = "Finished"`.
- Not final: `Not Started`, `1st Period`, `2nd Period`, `3rd Period`, `Over Time`.
- OpenAPI confirms normalized final codes: `final`, `final_overtime`, `final_penalties`. Other statuses such as `scheduled`, `live`, `intermission`, `postponed`, `suspended`, `abandoned`, `cancelled`, `unknown`, and `awaiting_result` are not final results.
- The archive classifier accepts only raw `Finished` or one of those three normalized final codes.
- Require both team names, valid UTC start time and both scores.
- Treat unknown statuses and `awaiting_result` as not final.

Source: https://sportstatsapi.com/docs/api/hockey-matches/

## Live Tennis API

Documented match statuses:
- Final lifecycle status: `completed`.
- Not final: `upcoming`, `live`.
- The match object has a separate `outcome`: `completed`, `retired`, `walkover`, `default`, `abandoned`, or `unresolved`.
- Full score shape is documented: `sets: [sets_p1, sets_p2]`; `games: [games_p1, games_p2]`, with each side holding one value per set (for example `[[6,3,2],[4,6,1]]` means 6-4, 3-6, 2-1). `sets` is sets won, not the games score. Preserve both arrays and the outcome separately; do not flatten them into one home/away score pair.
- Store the lifecycle status and outcome separately. `abandoned` and `unresolved` are not settled match results. Keep retirement / walkover / default distinctly labelled; do not treat them as ordinary completed full matches.
- Require both player identities and a valid match identity/time. Validate the full score representation before using it as a model target; the current live normalizer's first-set fields are not a complete match score.

Source: https://docs.livetennisapi.com/tennis-data-vocabulary.html

## Common archive acceptance checks

A result may be archived only when:
1. The source status is explicitly in the provider-specific final allowlist.
2. Both participants and the UTC start time are present and valid.
3. Both final scores are present and parseable; tennis must pass a sport-specific full-score validator.
4. The record has a stable provider ID, or a deterministic fallback key that passes collision checks.
5. The source and ingestion timestamp are recorded.

Never infer completion from elapsed time, non-null scores, a closed fixture list, or an unknown status. Unknown / postponed / cancelled / suspended / abandoned / unresolved records must not become normal win/loss training labels.

## Test cases required before archive writes are enabled

- Each final status listed above is accepted only for its own provider and sport.
- Live, scheduled, break/intermission, postponed, cancelled, suspended and abandoned statuses are rejected as ordinary final results.
- Unknown status and missing score are rejected.
- Missing participant, invalid UTC timestamp and malformed score are rejected.
- Tennis retirement, walkover, default, abandoned and unresolved outcomes remain distinguishable.
- Duplicate ingestion is idempotent; a corrected final score updates the same record.
- A provider outage never marks a match complete or erases an existing archived result.

## Current implementation decision

No production code or provider polling has been changed in this phase. The KHL normalized final enum and Live Tennis full-score/outcome shape are confirmed from provider OpenAPI/reference documentation. Automated tests require an explicit tennis outcome and label non-standard outcomes. Before enabling archive writes, still validate representative real payloads and review provider retention/training rights. Tennis archive ingestion additionally requires an entitled completed-results source; the current FREE live/upcoming feed is insufficient.

## Schema verification update — 2026-12-08

- SportStatsAPI OpenAPI dto.HockeyMatchResponse.status_code enum confirms final, final_overtime, and final_penalties as the normalized hockey final states. The same enum explicitly includes non-final / invalid states such as scheduled, live, intermission, postponed, suspended, abandoned, cancelled, unknown, and awaiting_result.
- Live Tennis API reference confirms sets is a two-element array of sets won, while games is two arrays containing per-set game counts. Keep both; a single pair of values is not a full tennis score. Keep lifecycle status and outcome as separate fields.
- These checks are documentation-level confirmations. No provider request, cron schedule, KV behavior, D1 write, or production refresh behavior was changed.
