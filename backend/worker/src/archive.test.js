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

import { historyDate, advanceHistory, currentSeasonStart, restoreRecent } from "./index.js";
test("season history resumes only after provider and database success", async () => {
  const values = new Map();
  const env = { DB:{}, D1_ARCHIVE_ENABLED:"true", SPORT_DATA:{
    get:k=>values.get(k), put:(k,v)=>values.set(k,v) } };
  const time = Date.UTC(2026,11,15,1,30);
  assert.equal(await historyDate(env,"football",time),"2026-12-13");
  await advanceHistory(env,"football","2026-12-13",time,false,true);
  await advanceHistory(env,"football","2026-12-13",time,true,false);
  assert.equal(values.size,0);
  await assert.doesNotReject(() => advanceHistory({...env, SPORT_DATA:{put(){throw Error("KV unavailable")}}}, "football","2026-12-13",time,true,true));
  await advanceHistory(env,"football","2026-12-13",time,true,true);
  assert.equal(await historyDate(env,"football",time),"2026-12-12");
  assert.equal(await historyDate(env,"hockey",time),"2026-12-13");
  assert.equal(await historyDate(env,"football",Date.UTC(2026,11,15,8,30)),"2026-12-14");
  assert.equal(await historyDate(env,"football",Date.UTC(2026,11,15,8,0)),"2026-12-16");
  assert.equal(await historyDate({},"football",time),"2026-12-16");
});
test("season history traverses every date and resets after July boundary", async () => {
  const values = new Map();
  const env = {DB:{},D1_ARCHIVE_ENABLED:"true",SPORT_DATA:{get:k=>values.get(k),put:(k,v)=>values.set(k,v)}};
  assert.equal(currentSeasonStart(Date.UTC(2026,0,1)),"2025-07-01");
  assert.equal(currentSeasonStart(Date.UTC(2026,6,1)),"2026-07-01");
  const time=Date.UTC(2026,11,15,1,30);
  const seen=new Set();
  for(let n=0;n<167;n++){
    const day=await historyDate(env,"football",time);
    if(seen.has(day)) break;
    seen.add(day);
    await advanceHistory(env,"football",day,time,true,true);
  }
  assert.equal(seen.size,166);
  assert.ok(seen.has("2026-07-01"));
  assert.equal(await historyDate(env,"football",Date.UTC(2027,6,3,1,30)),"2027-07-01");
  values.set("meta:history:season-cursor:football","2026-02-31");
  assert.equal(await historyDate(env,"football",time),"2026-12-13");
  assert.equal(await historyDate({...env,SPORT_DATA:{get(){throw Error("KV offline")}}},"football",time),"2026-12-14");
});
test("same numeric ID across sports stays separate and restored NHL IDs match Android", async () => {
  const rows = [];
  const db = { prepare() {return {bind(...args) {return {args, async all(){return {results: [
    {source:"SportAPI.ai",provider_event_id:"nhl:5",home_name:"A",away_name:"B",home_score:"2",away_score:"1",status:"FT",start_time_utc:NOW}
  ]}}}}}}, async batch(s) {rows.push(...s)} };
  await archiveFootballAndHockeyFeed(db, [ {...football,providerEventId:5}, {...football,providerEventId:5,sport:"Хоккей",source:"SportAPI.ai"} ], NOW);
  assert.equal(rows.length,2);
  assert.notEqual(rows[0].args[0],rows[1].args[0]);
  const env = { DB:db, D1_ARCHIVE_ENABLED:"true" };
  const feed = await restoreRecent(env,"hockey",{events:[]});
  assert.equal(feed.events[0].id,"sportapi-hockey-5");
  assert.equal((await restoreRecent(env,"hockey",feed)).events.length,1);
  assert.equal(await restoreRecent(env,"tennis",feed),feed);
});

test("SQLite replay restores scores through the Android feed with empty KV", {skip: Number(process.versions.node.split(".")[0]) < 23}, async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const { readFileSync } = await import("node:fs");
  const { default: worker, normalizeFootball, normalizeHockey } = await import("./index.js");
  const sql = new DatabaseSync(":memory:");
  try {
    sql.exec(readFileSync(new URL("../migrations/0001_create_matches.sql", import.meta.url), "utf8"));
    const db = { prepare(q) {
      const s = sql.prepare(q);
      return {first:()=>s.get(), bind(...a) {return {run:()=>s.run(...a), all:()=>({results:s.all(...a)})}}};
    }, batch:ss=>ss.forEach(s=>s.run()) };
    const time = new Date(Date.now()-86400000).toISOString();
    const games = [
      ...normalizeFootball({data:[{id:12,kickoff_utc:time,status:"FT",home_team:"A",away_team:"B",home_score:0,away_score:0}]}),
      ...normalizeHockey({data:[{id:12,start:time,status:"FT",home:{name:"AA",score:3},away:{name:"BB",score:2}}]})
    ];
    for(let i=0;i<2;i++) await archiveFootballAndHockeyFeed(db,games);
    assert.equal(sql.prepare("select count(*) n from matches").get().n,2);
    for(const sport of ["football","hockey"]) {
      const r = await worker.fetch(new Request("https://test.invalid/v1/events?sport="+sport),
        {DB:db,D1_ARCHIVE_ENABLED:"true",SPORT_DATA:{get:async()=>null}});
      const body = await r.json();
      assert.equal(body.events.length,1);
      assert.equal(body.events[0].id,"sportapi-"+sport+"-12");
      assert.equal(body.events[0].homeScore,sport==="football"?"0":"3");
    }
    const older = new Date(Date.now()-120*86400000).toISOString();
    await archiveFootballAndHockeyFeed(db, [
      {...games[0],providerEventId:44,startTime:older,league:"German Bundesliga"},
      {...games[0],providerEventId:45,startTime:older,league:"Other Cup"},
      {...games[1],providerEventId:46,startTime:older}
    ]);
    const env = { DB:db, D1_ARCHIVE_ENABLED:"true" };
    const f = await restoreRecent(env,"football",{events:[]});
    assert.deepEqual(f.events.map(e=>e.id).sort(), ["sportapi-football-12","sportapi-football-44"]);
    const h = await restoreRecent(env,"hockey",{events:[]});
    assert.deepEqual(h.events.map(e=>e.id).sort(), ["sportapi-hockey-12","sportapi-hockey-46"]);
  } finally { sql.close(); }
});

import { importCachedFinals } from "./index.js";
test("cached legacy IDs recover in blocks without overwriting corrections", {skip: Number(process.versions.node.split(".")[0]) < 23}, async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const { readFileSync } = await import("node:fs");
  const sql = new DatabaseSync(":memory:");
  try {
    sql.exec(readFileSync(new URL("../migrations/0001_create_matches.sql", import.meta.url), "utf8"));
    const kv = new Map();
    const env = { D1_ARCHIVE_ENABLED:"true", SPORT_DATA:{get:k=>kv.get(k),put:(k,v)=>kv.set(k,v)},
      DB:{prepare(q){return {bind:(...args)=>()=>sql.prepare(q).run(...args)}},batch:ss=>ss.forEach(s=>s())} };
    const rows = Array.from({length:554},(_,i)=>({...football,source:"SportAPI.ai",sport:"Футбол",
      homeScore:"0",awayScore:"0",startTime:"2025-01-02T10:00:00Z",id:"sportapi-football-"+i,providerEventId:null}));
    await archiveFootballAndHockeyFeed(env.DB, [{...rows[0],providerEventId:0,homeScore:"3"}]);
    await importCachedFinals(env,"football",[...rows,{...rows[0],id:"sportapi-football-800",status:"Scheduled"},
      {...rows[1],id:"sportapi-football-900",providerEventId:55}]);
    assert.equal(sql.prepare("select count(*) n from matches").get().n,554);
    assert.equal(sql.prepare("select home_score s from matches where provider_event_id='0'").get().s,"3");
    await archiveFootballAndHockeyFeed(env.DB,rows.slice(0,20).map((e,i)=>({...e,providerEventId:i,homeScore:"4"})));
    assert.equal(sql.prepare("select count(*) n from matches where home_score='4'").get().n,20);
    assert.equal(kv.size,1);
  } finally { sql.close(); }
});
