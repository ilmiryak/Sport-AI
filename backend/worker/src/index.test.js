import test from "node:test";
import assert from "node:assert/strict";
import worker, { normalizeFootball, normalizeHockey, normalizeTennis, normalizeKhl, mergeDailyEvents, providerErrorMessage, isFinalFootballStatus, isFinalNhlStatus, isFinalKhlStatus, isFinalTennisStatus, hasValidFinalScore, normalizeTennisArchiveScore, isValidIsoDate } from "./index.js";

test("football normalizer maps names, UTC time and scores", () => {
  const [event] = normalizeFootball({ data: [{
    id: 12, league_name: "Premier League", kickoff_utc: "2026-12-08T19:00:00Z",
    status: "FT", home_team: "Arsenal", away_team: "Leeds", home_score: 2, away_score: 1,
  }] });
  assert.equal(event.id, "sportapi-football-12");
  assert.equal(event.homeName, "Arsenal");
  assert.equal(event.awayScore, "1");
  assert.equal(event.startTime, "2026-12-08T19:00:00Z");
});

test("hockey normalizer preserves overtime status and score", () => {
  const [event] = normalizeHockey({ data: [{
    id: 21, league: { name: "NHL" }, start: "2026-12-08T20:00:00Z",
    status: "AOT", home: { name: "Home", score: 3 }, away: { name: "Away", score: 2 },
  }] });
  assert.equal(event.status, "AOT");
  assert.equal(event.homeScore, "3");
  assert.equal(event.league, "NHL");
});

test("KHL normalizer maps SportStatsAPI match fields", () => {
  const [event] = normalizeKhl({ data: [{
    id: 4901, league_id: "l49c", league_name: "Russia: KHL",
    start_at: "2026-12-08T16:30:00Z", status: "3rd Period",
    home_team: { id: 1, name: "Avangard Omsk", display_name: "Avangard Omsk", score: 3 },
    away_team: { id: 2, name: "Bars Kazan", display_name: "Bars Kazan", score: 2 },
  }] });
  assert.equal(event.id, "sportstats-khl-4901");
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
  assert.equal(event.homeScore, null);
  assert.equal(event.awayScore, null);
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


test("ISO date validator rejects impossible and malformed dates", () => {
  assert.equal(isValidIsoDate("2026-12-09"), true);
  assert.equal(isValidIsoDate("2026-02-29"), false);
  assert.equal(isValidIsoDate("2026-13-01"), false);
  assert.equal(isValidIsoDate("09-12-2026"), false);
  assert.equal(isValidIsoDate("2026-12-09T00:00:00Z"), false);
});

test("temporary KHL history endpoint makes one authenticated read-only provider request", async () => {
  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async (input, init) => {
    calls += 1;
    const requested = new URL(input);
    assert.equal(requested.hostname, "api.sportstatsapi.com");
    assert.equal(requested.searchParams.get("league_id"), "l49c");
    assert.equal(requested.searchParams.get("date_from"), "2026-12-01");
    assert.equal(requested.searchParams.get("date_to"), "2026-12-01");
    assert.equal(requested.searchParams.has("future"), false);
    assert.equal(init.headers.Authorization, "Bearer provider-test-key");
    return new Response(JSON.stringify({ data: [{
      id: 501, league_name: "Russia: KHL", start_at: "2026-12-01T16:30:00Z",
      status: "Finished",
      home_team: { name: "Home", score: 3 },
      away_team: { name: "Away", score: 2 },
    }] }), { status: 200, headers: { "content-type": "application/json" } });
  };
  try {
    const response = await worker.fetch(new Request(
      "https://worker.test/admin/khl-history?date=2026-12-01",
      { headers: { authorization: "Bearer refresh-test-token" } },
    ), {
      REFRESH_TOKEN: "refresh-test-token",
      SPORTSTATS_API_KEY: "provider-test-key",
      SPORT_DATA: { put: async () => { throw new Error("KV write must not happen"); } },
    }, { waitUntil: () => { throw new Error("background work must not start"); } });
    const body = await response.json();
    assert.equal(response.status, 200);
    assert.equal(calls, 1);
    assert.equal(body.count, 1);
    assert.equal(body.events[0].id, "sportstats-khl-501");
    assert.equal(body.events[0].status, "Finished");
    assert.equal(body.events[0].homeScore, "3");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("temporary KHL history endpoint rejects unauthorized and invalid-date requests before provider access", async () => {
  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async () => { calls += 1; throw new Error("provider must not be called"); };
  try {
    const env = { REFRESH_TOKEN: "refresh-test-token", SPORTSTATS_API_KEY: "provider-test-key" };
    const unauthorized = await worker.fetch(new Request(
      "https://worker.test/admin/khl-history?date=2026-12-01",
    ), env, {});
    assert.equal(unauthorized.status, 401);
    const invalid = await worker.fetch(new Request(
      "https://worker.test/admin/khl-history?date=2026-02-30",
      { headers: { authorization: "Bearer refresh-test-token" } },
    ), env, {});
    assert.equal(invalid.status, 400);
    assert.equal(calls, 0);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
