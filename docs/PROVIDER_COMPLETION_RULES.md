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
- The response also provides `status_code`, described as a normalized cross-sport code. The exact hockey final code should be verified against a real response / OpenAPI enum before coding; do not assume it from the raw status.
- Require both team names, valid UTC start time and both scores.
- Treat unknown statuses and `awaiting_result` as not final.

Source: https://sportstatsapi.com/docs/api/hockey-matches/

## Live Tennis API

Documented match statuses:
- Final lifecycle status: `completed`.
- Not final: `upcoming`, `live`.
- Separate terminal / outcome values include `completed`, `retired`, `walkover`, `default`, `abandoned`, `unresolved`.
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

No production code or provider polling has been changed in this phase. Before enabling archive writes, confirm the SportStatsAPI KHL `status_code` final enum from an actual response / OpenAPI schema and verify the full tennis score shape.