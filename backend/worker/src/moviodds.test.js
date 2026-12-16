import test from "node:test";
import assert from "node:assert/strict";
import {normalizeMoviOdds,refreshMoviOdds,shouldRefreshMovi} from "./moviodds.js";
import {mergeBetBoomOdds} from "./index.js";
const NOW="2026-12-15T12:00:00Z";
const match={id:"1",sport:"soccer",home:"Home",away:"Away",kickoff_utc:"2026-12-15T19:00:00Z",in_play:false,
 quotes:[["Home",2.1],["Draw",3.2],["Away",3.4]].map(([label,odds_dec])=>({group_id:"40",label,odds_dec,ts:NOW}))};
test("MoviOdds maps a complete football result to the existing Android markets",()=>{
 const normalized=normalizeMoviOdds({matches:[match]},"football",NOW);
 const events=mergeBetBoomOdds([{homeName:"Home",awayName:"Away",startTime:match.kickoff_utc}],normalized);
 assert.equal(events[0].betBoomOdds.markets["bet365:result"].stakes.x.factor,3.2);
 assert.equal(events[0].betBoomOdds.bookmakers[0],"bet365");
});
test("MoviOdds rejects ambiguous, suspended, wrong-sport and wrong-fixture markets",()=>{
 for(const bad of [
  {...match,sport:"tennis"},
  {...match,quotes:match.quotes.map(q=>({...q,suspended:true}))},
  {...match,quotes:[...match.quotes,match.quotes[0]]},
  {...match,quotes:match.quotes.map(q=>({...q,fixture_id:"other"}))},
  {...match,quotes:match.quotes.map(q=>({...q,group_id:"1777"}))},
  {...match,quotes:match.quotes.map(q=>({...q,odds_dec:0}))},
 ]) assert.deepEqual(normalizeMoviOdds({matches:[bad]},"football",NOW),[]);
 assert.throws(()=>normalizeMoviOdds({matches:[],warming:true},"football",NOW));
 assert.throws(()=>normalizeMoviOdds({},"football",NOW));
});
test("MoviOdds does not confuse hockey handicaps with match winners",()=>{
 const base={...match,sport:"ice_hockey",quotes:[
  {group_id:"972",side:"Home",line:"To Win",odds_dec:1.9},
  {group_id:"972",side:"Away",line:"To Win",odds_dec:2.1},
  {group_id:"972",side:"Home",line:"Line",odds_dec:4.2,label:"-1.5"}
 ]};
 const result=normalizeMoviOdds({matches:[base]},"hockey",NOW);
 assert.equal(result[0].oddsByBookmaker.bet365.markets.match_winner.stakes.w1.factor,1.9);
 const tennis={...match,sport:"tennis",quotes:["Home","Away"].map(label=>({group_id:"83",label,odds_dec:2}))};
 assert.equal(normalizeMoviOdds({matches:[tennis]},"tennis",NOW).length,1);
});
test("MoviOdds shares an hourly guard and never includes the key in URLs or stored errors",async()=>{
 const data=new Map(),calls=[];
 const env={MOVIODDS_API_KEY:"private-key",SPORT_DATA:{get:k=>data.get(k),put:(k,v)=>data.set(k,v)}};
 const fetcher=async(url,options)=>{
  calls.push(url);assert.equal(options.headers["X-API-Key"],"private-key");
  const sport=new URL(url).searchParams.get("sport");
  return sport==="soccer" ? Response.json({matches:[match]}) : new Response("private-key",{status:401});
 };
 await refreshMoviOdds(env,Date.parse(NOW),fetcher);
 await refreshMoviOdds(env,Date.parse(NOW)+1000,fetcher);
 assert.equal(calls.length,3);
 assert.ok(calls.every(url=>!url.includes("private-key")));
 assert.equal(JSON.parse(data.get("meta:movi:last-status")).updated[0].count,1);
 assert.ok(!JSON.stringify([...data]).includes("private-key"));
 assert.equal(shouldRefreshMovi(NOW,Date.parse(NOW)+3600000),true);
 assert.equal(shouldRefreshMovi(NOW,Date.parse(NOW)+3599999),false);
});

const nhlKickoff = "2026-10-03T23:07:00Z";
const nhlEvent = {
  id: "nhl-app-1", sport: "Хоккей", league: "National Hockey League",
  homeName: "Buffalo Sabres", awayName: "Chicago Blackhawks", startTime: nhlKickoff,
};
const bhMatch = {
  id: "197968190", sport: "ice_hockey", league: "NHL",
  home: "BUF Sabres", away: "CHI Blackhawks", kickoff_utc: nhlKickoff, in_play: false,
  quotes: [
    { group_id: "972", line: "To Win", side: "BUF Sabres", odds_dec: 1.9 },
    { group_id: "972", line: "To Win", side: "CHI Blackhawks", odds_dec: 2.1 },
  ],
};
const hockeySnapshot = (matches = [bhMatch]) => normalizeMoviOdds({ matches }, "hockey", NOW);

test("MoviOdds NHL abbreviations reach the real Worker event response", async () => {
  const { default: worker } = await import("./index.js");
  const snapshots = new Map([
    ["events:hockey", { events: [nhlEvent], updatedAt: NOW }],
    ["odds:movi:hockey", { matches: hockeySnapshot(), source: "MoviOdds · bet365", updatedAt: NOW }],
  ]);
  const env = { MOVIODDS_API_KEY: "local-test-placeholder", SPORT_DATA: { get: async k => snapshots.get(k) } };
  const response = await worker.fetch(new Request("https://test.invalid/v1/events?sport=hockey"), env, {});
  assert.equal(response.status, 200);
  const event = (await response.json()).events.find(e => e.id === nhlEvent.id);
  const prices = event?.betBoomOdds?.markets?.["bet365:match_winner"]?.stakes;
  assert.equal(prices?.w1.factor, 1.9);
  assert.equal(prices?.w2.factor, 2.1);
});

test("NHL aliases do not match wrong sides, leagues, times, or ambiguous fixtures", () => {
  for (const event of [
    { ...nhlEvent, homeName: nhlEvent.awayName, awayName: nhlEvent.homeName },
    { ...nhlEvent, awayName: "Chicago Wolves" },
    { ...nhlEvent, league: "AHL" },
    { ...nhlEvent, sport: "Футбол" },
    { ...nhlEvent, startTime: "2026-10-04T02:08:00Z" },
  ]) assert.equal(mergeBetBoomOdds([event], hockeySnapshot())[0].betBoomOdds, undefined);

  for (const matches of [
    [{ ...bhMatch, league: "AHL" }],
    [{ ...bhMatch, league: undefined }],
    [bhMatch, { ...bhMatch, id: "duplicate" }],
  ]) assert.equal(mergeBetBoomOdds([nhlEvent], hockeySnapshot(matches))[0].betBoomOdds, undefined);
});

test("An NHL quote found through exact and alias keys is not counted twice", () => {
  const event = { ...nhlEvent, homeName: bhMatch.home, awayName: bhMatch.away };
  assert.equal(mergeBetBoomOdds([event], hockeySnapshot())[0].betBoomOdds?.bookmakers[0], "bet365");
});
