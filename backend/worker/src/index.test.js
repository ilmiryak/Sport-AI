import test from "node:test";
import assert from "node:assert/strict";
import { normalizeFootball, normalizeHockey, normalizeTennis } from "./index.js";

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
