import test from "node:test";
import assert from "node:assert/strict";
import { normalizeFootball, normalizeHockey, normalizeTennis, normalizeKhl, mergeDailyEvents, providerErrorMessage, isFinalFootballStatus, isFinalNhlStatus, isFinalKhlStatus, isFinalTennisStatus, hasValidFinalScore, normalizeTennisArchiveScore, isKhlScheduledRefreshDue, shouldRunKhlRefresh, getKhlQueryDateRange, KHL_LOOKAHEAD_DAYS, normalizeBetBoomMatches, mergeBetBoomOdds, shouldRunBetBoomRefresh, isBetBoomSnapshotFresh, hasBetBoomOddsSnapshot, shouldRunTennisRefresh } from "./index.js";

test("football normalizer maps names, UTC time and scores", () => {
  const [event] = normalizeFootball({ data: [{
    id: 12, league_name: "Premier League", kickoff_utc: "2026-12-08T19:00:00Z",
    status: "FT", home_team: "Arsenal", away_team: "Leeds", home_score: 2, away_score: 1,
  }] });
  assert.equal(event.id, "sportapi-football-12");
  assert.equal(event.providerEventId, "12");
  assert.equal(JSON.parse(JSON.stringify(event)).providerEventId, "12");
  assert.equal(event.homeName, "Arsenal");
  assert.equal(event.awayScore, "1");
  assert.equal(event.startTime, "2026-12-08T19:00:00Z");
});

test("hockey normalizer preserves overtime status and score", () => {
  const [event] = normalizeHockey({ data: [{
    id: 21, league: { name: "NHL" }, start: "2026-12-08T20:00:00Z",
    status: "AOT", home: { name: "Home", score: 3 }, away: { name: "Away", score: 2 },
  }] });
  assert.equal(event.providerEventId, "21");
  assert.equal(event.status, "AOT");
  assert.equal(event.homeScore, "3");
  assert.equal(event.league, "NHL");
});

test("representative NHL final fixture preserves the original provider ID", () => {
  const [event] = normalizeHockey({ data: [{
    id: 3955,
    league: { name: "National Hockey League" },
    start: "2026-12-08T00:00:00Z",
    status: "AP",
    home: { name: "Tampa Bay Lightning", score: 2 },
    away: { name: "Columbus Blue Jackets", score: 3 },
  }] });
  assert.equal(event.id, "sportapi-hockey-3955");
  assert.equal(event.providerEventId, "3955");
  assert.equal(event.status, "AP");
  assert.equal(event.homeScore, "2");
  assert.equal(event.awayScore, "3");
  assert.equal(JSON.parse(JSON.stringify(event)).providerEventId, "3955");
});

test("KHL normalizer maps SportStatsAPI match fields", () => {
  const [event] = normalizeKhl({ data: [{
    id: 4901, league_id: "l49c", league_name: "Russia: KHL",
    start_at: "2026-12-08T16:30:00Z", status: "3rd Period",
    home_team: { id: 1, name: "Avangard Omsk", display_name: "Avangard Omsk", score: 3 },
    away_team: { id: 2, name: "Bars Kazan", display_name: "Bars Kazan", score: 2 },
  }] });
  assert.equal(event.id, "sportstats-khl-4901");
  assert.equal(event.providerEventId, "4901");
  assert.equal(event.sport, "Хоккей");
  assert.equal(event.league, "Russia: KHL");
  assert.equal(event.homeName, "Avangard Omsk");
  assert.equal(event.awayName, "Bars Kazan");
  assert.equal(event.homeScore, "3");
  assert.equal(event.status, "3rd Period");
  assert.equal(event.source, "SportStatsAPI");
});

test("tennis normalizer does not invent a score when it is absent", () => {
  const [event] = normalizeTennis({ data: [{
    id: 31, tournament: "ATP event", status: "upcoming",
    scheduled_time: "2026-12-08T12:00:00Z",
    players: { p1: { name: "Player A" }, p2: { name: "Player B" } },
    score: null,
  }] });
  assert.equal(event.homeName, "Player A");
  assert.equal(event.providerEventId, "31");
  assert.equal(event.homeScore, null);
  assert.equal(event.awayScore, null);
});

test("tennis normalizer preserves set wins and per-set games", () => {
  const [event] = normalizeTennis({ data: [{
    id: 32, tournament: "ATP event", status: "live",
    scheduled_time: "2026-12-10T12:00:00Z",
    players: { p1: { name: "Player A" }, p2: { name: "Player B" } },
    score: { sets: [1, 0], games: [[6, 3], [4, 2]] },
  }] });
  assert.equal(event.homeScore, "1");
  assert.equal(event.awayScore, "0");
  assert.equal(event.tennisGamesScore, "6-4, 3-2");
});

test("normalizers discard incomplete rows", () => {
  assert.deepEqual(normalizeFootball({ data: [{ id: 1, home_team: "Only one team" }] }), []);
  assert.deepEqual(normalizeHockey({ data: null }), []);
});


test("daily merge keeps prior events for dates whose requests failed", () => {
  const previous = [
    { id: "old-today", startTime: "2026-12-08T10:00:00Z" },
    { id: "old-tomorrow", startTime: "2026-12-09T10:00:00Z" },
  ];
  const fresh = [{ id: "new-today", startTime: "2026-12-08T11:00:00Z" }];
  const merged = mergeDailyEvents(previous, fresh, ["2026-12-08"]);
  assert.deepEqual(merged.map((event) => event.id), ["new-today", "old-tomorrow"]);
});

test("successful empty date removes old events only for that date", () => {
  const previous = [
    { id: "today", startTime: "2026-12-08T10:00:00Z" },
    { id: "tomorrow", startTime: "2026-12-09T10:00:00Z" },
  ];
  const merged = mergeDailyEvents(previous, [], ["2026-12-08"]);
  assert.deepEqual(merged.map((event) => event.id), ["tomorrow"]);
});

test("failed refresh with no successful dates does not replace existing events", () => {
  const previous = [{ id: "kept", startTime: "2026-12-08T10:00:00Z" }];
  const merged = mergeDailyEvents(previous, [], []);
  assert.deepEqual(merged, previous);
});

test("provider error parser extracts a useful message from API error objects", () => {
  assert.equal(providerErrorMessage({ code: "QUOTA_EXCEEDED", message: "Daily limit reached" }), "Daily limit reached");
  assert.equal(providerErrorMessage({ code: "UNAUTHORIZED" }), "UNAUTHORIZED");
  assert.equal(providerErrorMessage("Access denied"), "Access denied");
  assert.equal(providerErrorMessage(null), "Provider rejected request");
});


test("provider-specific final status allowlists reject live and unknown states", () => {
  for (const status of ["FT", "AET", "PENS"]) assert.equal(isFinalFootballStatus(status), true);
  for (const status of ["NS", "LIVE", "POST", "CANC", "SUSP", "unknown", ""]) assert.equal(isFinalFootballStatus(status), false);

  for (const status of ["FT", "AOT", "AP"]) assert.equal(isFinalNhlStatus(status), true);
  for (const status of ["NS", "P1", "P2", "P3", "OT", "POST", "CANC", "SUSP", "ABD", "unknown"]) assert.equal(isFinalNhlStatus(status), false);

  for (const status of ["Finished", "final", "final_overtime", "final_penalties"]) assert.equal(isFinalKhlStatus(status), true);
  for (const status of ["Not Started", "1st Period", "2nd Period", "3rd Period", "Over Time", "awaiting_result", "FT", "unknown", ""]) {
    assert.equal(isFinalKhlStatus(status), false);
  }

  assert.equal(isFinalTennisStatus("completed"), true);
  for (const status of ["upcoming", "live", "retired", "walkover", "default", "abandoned", "unresolved", "unknown", ""]) {
    assert.equal(isFinalTennisStatus(status), false);
  }
});

test("final score validator rejects missing, malformed and negative scores", () => {
  assert.equal(hasValidFinalScore(2, 1), true);
  assert.equal(hasValidFinalScore("0", "3"), true);
  assert.equal(hasValidFinalScore(null, 1), false);
  assert.equal(hasValidFinalScore("", 1), false);
  assert.equal(hasValidFinalScore("not-a-score", 1), false);
  assert.equal(hasValidFinalScore(-1, 1), false);
});

test("KHL normalizer preserves normalized final status_code when raw status is absent", () => {
  const [event] = normalizeKhl({ data: [{
    match_id: 902, league_name: "Russia: KHL",
    start_at: "2026-12-15T16:30:00Z", status_code: "final_overtime",
    home_team: { name: "Home", score: 3 },
    away_team: { name: "Away", score: 2 },
  }] });
  assert.equal(event.status, "final_overtime");
  assert.equal(isFinalKhlStatus(event.status), true);
});

test("tennis archive score validator retains sets and per-set games", () => {
  assert.deepEqual(normalizeTennisArchiveScore({
    sets: [2, 1],
    games: [[6, 3, 2], [4, 6, 1]],
  }), { sets: [2, 1], games: [[6, 3, 2], [4, 6, 1]] });
  assert.equal(normalizeTennisArchiveScore({ sets: [2, 1], games: [[6, 3], [4]] }), null);
  assert.equal(normalizeTennisArchiveScore({ sets: [2], games: [[6], [4]] }), null);
  assert.equal(normalizeTennisArchiveScore({ sets: [2, 1], games: [[6, "x"], [4, 6]] }), null);
  assert.equal(normalizeTennisArchiveScore({ sets: [2, 1], games: [[6, null], [4, 6]] }), null);
  assert.equal(normalizeTennisArchiveScore(null), null);
});


test("manual and scheduled tennis refreshes share a 30-minute quota guard", () => {
  const now = Date.parse("2026-12-10T12:00:00Z");
  assert.equal(shouldRunTennisRefresh(null, now), true);
  assert.equal(shouldRunTennisRefresh("2026-12-10T11:30:00Z", now), true);
  assert.equal(shouldRunTennisRefresh("2026-12-10T11:45:00Z", now), false);
  assert.equal(shouldRunTennisRefresh("invalid", now), true);
  assert.equal(shouldRunTennisRefresh("2026-12-10T12:01:00Z", now), false);
});

test("scheduled KHL refresh runs only at the top of each UTC hour", () => {
  assert.equal(isKhlScheduledRefreshDue("2026-12-09T10:00:00.000Z"), true);
  assert.equal(isKhlScheduledRefreshDue("2026-12-09T10:30:00.000Z"), false);
  assert.equal(isKhlScheduledRefreshDue("2026-12-09T11:00:00.000Z"), true);
  assert.equal(isKhlScheduledRefreshDue(1796812200000), false);
  assert.equal(isKhlScheduledRefreshDue("not-a-date"), false);
});


test("KHL upcoming query covers seven days and handles month and year boundaries", () => {
  assert.equal(KHL_LOOKAHEAD_DAYS, 7);
  assert.deepEqual(getKhlQueryDateRange(new Date("2026-12-10T14:00:00.000Z")), {
    from: "2026-12-10",
    to: "2026-12-17",
  });
  assert.deepEqual(getKhlQueryDateRange(new Date("2026-12-29T23:59:00.000Z")), {
    from: "2026-12-29",
    to: "2027-01-05",
  });
  assert.throws(() => getKhlQueryDateRange(new Date("invalid")), /invalid_khl_query_date/);
});

test("KHL one-hour throttle applies equally to scheduled and manual refresh attempts", () => {
  const now = Date.parse("2026-12-10T12:00:00.000Z");
  assert.equal(shouldRunKhlRefresh(null, now), true);
  assert.equal(shouldRunKhlRefresh("2026-12-10T11:30:00.000Z", now), false);
  assert.equal(shouldRunKhlRefresh("2026-12-10T11:00:00.000Z", now), true);
  assert.equal(shouldRunKhlRefresh("not-a-date", now), true);
  assert.equal(shouldRunKhlRefresh("2026-12-10T12:01:00.000Z", now), false);
});

test("BetBoom normalizer reads only matches with bookmaker odds", () => {
  const [match] = normalizeBetBoomMatches({ matches: [{
    id: 501,
    startTimestamp: Date.parse("2026-12-10T18:00:00Z"),
    homeTeam: { name: "Arsenal" },
    awayTeam: { name: "Leeds" },
    oddsBk: { betboom: { isBettingActive: true, markets: { match_result: {} } } },
  }, {
    id: 502,
    startTimestamp: Date.parse("2026-12-10T19:00:00Z"),
    homeTeam: { name: "Team A" },
    awayTeam: { name: "Team B" },
    oddsBk: {},
  }] });
  assert.equal(match.id, "501");
  assert.equal(match.homeNames[0], "Arsenal");
  assert.equal(match.betBoomOdds.isBettingActive, true);
});

test("bookmaker odds normalization keeps all supported bookmakers and labels their markets", () => {
  const normalized = normalizeBetBoomMatches({ matches: [{
    id: 503,
    startTimestamp: Date.parse("2026-12-10T18:00:00Z"),
    homeTeam: { name: "Arsenal" },
    awayTeam: { name: "Leeds" },
    oddsBk: {
      melbet: { isBettingActive: true, markets: { result: { name: { ru: "Исход" }, stakes: {} } } },
      pari: { isBettingActive: true, markets: { result: { name: { ru: "Исход" }, stakes: {} } } },
      marathon: { isBettingActive: false, markets: { total: { name: { ru: "Тотал" }, stakes: {} } } },
      betboom: { isBettingActive: true, markets: { result: { name: { ru: "Исход" }, stakes: {} } } },
      pinnacle: { isBettingActive: true, markets: { result: { name: { ru: "Исход" }, stakes: {} } } },
    },
  }] });
  assert.deepEqual(Object.keys(normalized[0].oddsByBookmaker), [
    "melbet", "pari", "marathon", "betboom", "pinnacle",
  ]);
  const [event] = mergeBetBoomOdds([{
    id: "multi", homeName: "Arsenal", awayName: "Leeds", startTime: "2026-12-10T18:00:00Z",
  }], normalized);
  assert.equal(event.betBoomOdds.bookmakers.length, 5);
  assert.equal(event.betBoomOdds.markets["melbet:result"].name.ru, "Melbet · Исход");
  assert.equal(event.betBoomOdds.markets["pinnacle:result"].name.ru, "Pinnacle · Исход");
  assert.equal(event.betBoomOdds.isBettingActive, true);
});

test("BetBoom normalizer rejects malformed provider payloads", () => {
  assert.throws(
    () => normalizeBetBoomMatches({ error: "temporary provider error" }),
    /matches is not an array/
  );
  assert.deepEqual(normalizeBetBoomMatches({ matches: [] }), []);
});

test("BetBoom odds attach only to an exact team pair and a nearby start time", () => {
  const odds = normalizeBetBoomMatches({ matches: [{
    id: 501,
    startTimestamp: Date.parse("2026-12-10T18:00:00Z"),
    homeTeam: { name: "Arsenal" },
    awayTeam: { name: "Leeds" },
    oddsBk: { betboom: { isBettingActive: true, markets: {} } },
  }] });
  const events = [
    { id: "a", homeName: "Arsenal", awayName: "Leeds", startTime: "2026-12-10T18:30:00Z" },
    { id: "b", homeName: "Arsenal", awayName: "Chelsea", startTime: "2026-12-10T18:00:00Z" },
    { id: "c", homeName: "Arsenal", awayName: "Leeds", startTime: "2026-12-11T00:00:00Z" },
  ];
  const merged = mergeBetBoomOdds(events, odds);
  assert.equal(merged[0].betBoomOdds.isBettingActive, true);
  assert.equal(merged[1].betBoomOdds, undefined);
  assert.equal(merged[2].betBoomOdds, undefined);

  // Same competitors in reversed order must not receive side-specific odds.
  const reversed = mergeBetBoomOdds([
    { id: "d", homeName: "Leeds", awayName: "Arsenal", startTime: "2026-12-10T18:00:00Z" },
  ], odds);
  assert.equal(reversed[0].betBoomOdds, undefined);
});

test("stale BetBoom odds remain displayable and freshness is only a warning", () => {
  const now = Date.parse("2026-12-10T12:00:00Z");
  const staleSnapshot = { updatedAt: "2026-12-10T08:00:00Z", matches: [{ id: "501" }] };
  assert.equal(isBetBoomSnapshotFresh("2026-12-10T10:00:00Z", now), true);
  assert.equal(isBetBoomSnapshotFresh(staleSnapshot.updatedAt, now), false);
  assert.equal(isBetBoomSnapshotFresh("2026-12-10T12:01:00Z", now), false);
  assert.equal(isBetBoomSnapshotFresh("not-a-date", now), false);
  assert.equal(isBetBoomSnapshotFresh(null, now), false);
  assert.equal(hasBetBoomOddsSnapshot(staleSnapshot), true);
  assert.equal(hasBetBoomOddsSnapshot({ matches: [] }), false);
  assert.equal(hasBetBoomOddsSnapshot(null), false);
});

test("BetBoom refresh throttle respects the two-hour interval", () => {
  const now = Date.parse("2026-12-10T12:00:00Z");
  assert.equal(shouldRunBetBoomRefresh(null, now), true);
  assert.equal(shouldRunBetBoomRefresh("2026-12-10T10:30:00Z", now), false);
  assert.equal(shouldRunBetBoomRefresh("2026-12-10T10:00:00Z", now), true);
  assert.equal(shouldRunBetBoomRefresh("invalid", now), true);
});

test("odds index deduplicates aliases but rejects ambiguous matches", () => {
  const startTime = "2026-12-10T18:00:00Z";
  const event = { homeName: "Malaga", awayName: "Leeds", startTime };
  const match = {
    homeNames: ["Málaga", "MALAGA", "Malaga FC"], awayNames: ["Leeds United", "Leeds"],
    startTimestamp: Date.parse(startTime) + 10800000,
    betBoomOdds: { isBettingActive: true, markets: {} },
  };
  const merge = (...matches) => mergeBetBoomOdds([event], matches)[0];
  assert.ok(merge(match).betBoomOdds);
  assert.equal(merge(match, { ...match }), event);
  assert.equal(merge({ ...match, startTimestamp: match.startTimestamp + 1 }), event);
  assert.equal(merge(null, { ...match, awayNames: [] }), event);
});

test("odds matching does not rescan all aliases for every event", () => {
  let reads = 0;
  const events = Array.from({ length: 100 }, (_, i) => ({
    homeName: "Home " + i, awayName: "Away", startTime: "2026-12-10T18:00:00Z",
  }));
  const matches = events.map(event => ({
    get homeNames() { reads++; return [event.homeName]; },
    awayNames: ["Away"], startTimestamp: Date.parse(event.startTime),
    betBoomOdds: { isBettingActive: true, markets: {} },
  }));
  assert.ok(mergeBetBoomOdds(events, matches).every(event => event.betBoomOdds));
  assert.ok(reads <= matches.length * 3);
});

import worker from "./index.js";

async function dataStatus(status, row, attempt = status?.checkedAt) {
  const env = {
    DB: { prepare(sql) {
      assert.equal(sql, "SELECT 1 AS present FROM matches LIMIT 1");
      return { first: async () => row };
    } },
    APISPORT_API_KEY: "private-key",
    SPORT_DATA: { get: async key => key.endsWith("last-status") ? status : attempt },
  };
  const response = await worker.fetch(new Request("https://test.invalid/health/data"), env);
  return response.json();
}

test("data health reports archive presence and redacts provider errors", async () => {
  const result = await dataStatus({ ok: false, checkedAt: new Date().toISOString(),
    errors: ["Provider HTTP 429: private-key", "unknown private-key"],
    updated: [{ sport: "hockey", count: 10, detail: "private-key" }] }, { present: 1 });
  assert.equal(result.archive, "populated");
  assert.equal(result.odds.state, "failed");
  assert.deepEqual(result.odds.errors, ["http_429", "unknown"]);
  assert.ok(!JSON.stringify(result).includes("private-key"));
});

test("data health distinguishes empty archive and missing, stale or incomplete odds updates", async () => {
  const empty = await dataStatus(null, null);
  assert.equal(empty.archive, "empty");
  assert.equal(empty.odds.state, "unknown");
  const old = { ok: true, checkedAt: "2020-01-01T00:00:00Z" };
  assert.equal((await dataStatus(old)).odds.state, "stale");
  assert.equal((await dataStatus(old, null, new Date().toISOString())).odds.state, "no_result");
  assert.equal((await dataStatus({ ok: true, checkedAt: new Date().toISOString() })).odds.state, "ok");
});
