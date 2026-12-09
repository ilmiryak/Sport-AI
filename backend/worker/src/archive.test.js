import test from "node:test";
import assert from "node:assert/strict";
import { archiveCompletedMatches, archiveFootballAndHockeyFeed, buildArchiveRecord } from "./archive.js";
import { normalizeKhl } from "./index.js";

const NOW = "2026-12-09T12:00:00.000Z";

const football = {
  sport: "football",
  source: "SportAPI.ai",
  providerEventId: "fixture-101",
  league: "Premier League",
  startTime: "2026-12-08T19:00:00Z",
  status: "FT",
  homeName: "Arsenal",
  awayName: "Leeds",
  homeScore: 2,
  awayScore: 1,
};

test("archive accepts a verified football final and normalizes identity", () => {
  const row = buildArchiveRecord(football, NOW);
  assert.equal(row.matchId, "SportAPI.ai:fixture-101");
  assert.equal(row.sport, "football");
  assert.equal(row.homeScore, "2");
  assert.equal(row.completedAt, NOW);
  assert.equal(row.providerEventId, "fixture-101");
});


test("archive accepts the current Russian feed labels and identifies NHL/KHL by source", () => {
  const footballRow = buildArchiveRecord({ ...football, sport: "Футбол" }, NOW);
  assert.equal(footballRow.sport, "football");
  const nhlRow = buildArchiveRecord({
    ...football, sport: "Хоккей", source: "SportAPI.ai", status: "FT",
  }, NOW);
  assert.equal(nhlRow.sport, "hockey");
  const khlRow = buildArchiveRecord({
    ...football, sport: "Хоккей", source: "SportStatsAPI", status: "Finished",
  }, NOW);
  assert.equal(khlRow.sport, "hockey");
  assert.equal(buildArchiveRecord({
    ...football, sport: "Хоккей", source: "Unknown provider", status: "FT",
  }, NOW), null);
});

test("archive rejects live, unknown, incomplete and malformed football results", () => {
  assert.equal(buildArchiveRecord({ ...football, status: "LIVE" }, NOW), null);
  assert.equal(buildArchiveRecord({ ...football, status: "mystery" }, NOW), null);
  assert.equal(buildArchiveRecord({ ...football, homeScore: null }, NOW), null);
  assert.equal(buildArchiveRecord({ ...football, startTime: "tomorrow" }, NOW), null);
  assert.equal(buildArchiveRecord({ ...football, startTime: "2026-02-30T19:00:00Z" }, NOW), null);
  assert.equal(buildArchiveRecord({ ...football, homeScore: "1.5" }, NOW), null);
  assert.equal(buildArchiveRecord({ ...football, awayName: "" }, NOW), null);
});

test("KHL provider-shaped Finished result passes normalizer and archive validation", () => {
  const [event] = normalizeKhl({ data: [{
    id: 987654,
    league_name: "Russia: Khl",
    start_at: "2026-12-08T16:30:00Z",
    status: "Finished",
    home_team: { display_name: "Sochi", score: 2 },
    away_team: { display_name: "Magnitogorsk", score: 4 },
  }] });
  assert.equal(event.source, "SportStatsAPI");
  assert.equal(event.providerEventId, "987654");
  assert.equal(event.status, "Finished");
  const row = buildArchiveRecord(event, NOW);
  assert.equal(row.matchId, "SportStatsAPI:987654");
  assert.equal(row.sport, "hockey");
  assert.equal(row.homeScore, "2");
  assert.equal(row.awayScore, "4");
  assert.equal(row.completedAt, NOW);
});

test("archive accepts documented KHL final codes and raw Finished", () => {
  for (const status of ["Finished", "final", "final_overtime", "final_penalties"]) {
    assert.ok(buildArchiveRecord({
      ...football, sport: "khl", source: "SportStatsAPI", status,
    }, NOW));
  }
  assert.equal(buildArchiveRecord({
    ...football, sport: "khl", source: "SportStatsAPI", status: "awaiting_result",
  }, NOW), null);
});

test("tennis archive requires and preserves the complete score and outcome", () => {
  const row = buildArchiveRecord({
    sport: "tennis",
    source: "Live Tennis API",
    providerEventId: "match-77",
    startTime: "2026-12-08T10:00:00Z",
    status: "completed",
    outcome: "completed",
    homeName: "Player A",
    awayName: "Player B",
    scoreDetail: { sets: [2, 1], games: [[6, 3, 2], [4, 6, 1]] },
  }, NOW);
  assert.deepEqual(JSON.parse(row.scoreDetailJson), {
    sets: [2, 1], games: [[6, 3, 2], [4, 6, 1]],
  });
  assert.equal(row.homeScore, "2");
  assert.equal(row.awayScore, "1");
  assert.equal(row.outcome, "completed");
  assert.equal(buildArchiveRecord({
    sport: "tennis", source: "Live Tennis API", startTime: "2026-12-08T10:00:00Z",
    status: "completed", homeName: "A", awayName: "B",
  }, NOW), null);
  assert.equal(buildArchiveRecord({
    sport: "tennis", source: "Live Tennis API", startTime: "2026-12-08T10:00:00Z",
    status: "completed", outcome: null, homeName: "A", awayName: "B",
    scoreDetail: { sets: [2, 0], games: [[6, 6], [3, 4]] },
  }, NOW), null);
});

test("tennis retirement and walkover remain explicitly labelled", () => {
  for (const outcome of ["retired", "walkover", "default"]) {
    const row = buildArchiveRecord({
      sport: "tennis", source: "Live Tennis API", providerEventId: outcome,
      startTime: "2026-12-08T10:00:00Z", status: "completed", outcome,
      homeName: "A", awayName: "B",
      scoreDetail: { sets: [1, 0], games: [[6], [2]] },
    }, NOW);
    assert.equal(row.outcome, outcome);
    assert.deepEqual(JSON.parse(row.dataQualityFlags), [`non_standard_tennis_outcome:${outcome}`]);
  }
  for (const outcome of ["abandoned", "unresolved", "unknown"]) {
    assert.equal(buildArchiveRecord({
      sport: "tennis", source: "Live Tennis API", providerEventId: outcome,
      startTime: "2026-12-08T10:00:00Z", status: "completed", outcome,
      homeName: "A", awayName: "B",
      scoreDetail: { sets: [1, 0], games: [[6], [2]] },
    }, NOW), null);
  }
});

test("fallback identity is deterministic and visibly flagged", () => {
  const a = buildArchiveRecord({ ...football, providerEventId: null }, NOW);
  const b = buildArchiveRecord({ ...football, providerEventId: null }, NOW);
  assert.equal(a.matchId, b.matchId);
  assert.deepEqual(JSON.parse(a.dataQualityFlags), ["deterministic_fallback_id"]);
});

test("D1 repository batches only accepted records and reports rejected rows", async () => {
  const calls = [];
  const db = {
    prepare(sql) {
      return { bind(...values) { calls.push({ sql, values }); return { sql, values }; } };
    },
    async batch(statements) { calls.push({ batchSize: statements.length }); },
  };
  const result = await archiveCompletedMatches(db, [football, { ...football, status: "LIVE" }], NOW);
  assert.deepEqual(result, { accepted: 1, rejected: 1 });
  assert.equal(calls.at(-1).batchSize, 1);
  assert.match(calls[0].sql, /ON CONFLICT\(match_id\) DO UPDATE/);
  assert.match(calls[0].sql, /first_seen_at/);
});

test("D1 repository handles empty batches and rejects missing binding", async () => {
  const db = { prepare() { throw new Error("should not prepare"); }, async batch() {} };
  assert.deepEqual(await archiveCompletedMatches(db, [{ ...football, status: "LIVE" }], NOW), {
    accepted: 0, rejected: 1,
  });
  await assert.rejects(() => archiveCompletedMatches(null, [football], NOW), /DB is not configured/);
});


test("football/hockey feed archiver excludes tennis and uses normalized feed IDs", async () => {
  const calls = [];
  const db = {
    prepare(sql) { return { bind(...values) { calls.push({ sql, values }); return { sql, values }; } }; },
    async batch(statements) { calls.push({ batchSize: statements.length }); },
  };
  const result = await archiveFootballAndHockeyFeed(db, [
    { ...football, providerEventId: 101, id: "sportapi-football-101" },
    { ...football, providerEventId: 202, sport: "Хоккей", source: "SportStatsAPI", status: "Finished", id: "sportstats-khl-202" },
    { sport: "Теннис", source: "Live Tennis API", status: "completed", id: "tennis-303" },
  ], NOW);
  assert.deepEqual(result, { accepted: 2, rejected: 0 });
  assert.equal(calls.at(-1).batchSize, 2);
  assert.match(calls[0].sql, /ON CONFLICT\(match_id\) DO UPDATE/);
  assert.equal(calls[0].values[0], "SportAPI.ai:101");
  assert.equal(calls[0].values[12], "101");
});
