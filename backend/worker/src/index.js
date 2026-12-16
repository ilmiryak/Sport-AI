import { refreshMoviOdds } from "./moviodds.js";
import { archiveCompletedMatches, archiveFootballAndHockeyFeed } from "./archive.js";
import { createExcelArchive } from "./archive-export.js";

const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET, POST, OPTIONS",
  "access-control-allow-headers": "content-type, authorization",
};
const SPORTS = {
  football: "Футбол",
  tennis: "Теннис",
  hockey: "Хоккей",
};

function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), { status, headers: { ...JSON_HEADERS, ...extra } });
}
function list(payload) {
  return Array.isArray(payload?.data) ? payload.data : [];
}
function text(value, fallback = "") {
  return value == null ? fallback : String(value);
}
function eventBase({ id, providerEventId, sport, league, startTime, status, homeName, awayName, homeScore, awayScore, tennisGamesScore, source }) {
  if (!id || !homeName || !awayName) return null;
  return {
    id: String(id),
    providerEventId: providerEventId == null ? null : String(providerEventId),
    sport,
    league: text(league, "Турнир не указан"),
    name: `${homeName} — ${awayName}`,
    startTime: text(startTime),
    status: text(status, "Статус не указан"),
    homeName: text(homeName),
    awayName: text(awayName),
    homeScore: homeScore == null ? null : text(homeScore),
    awayScore: awayScore == null ? null : text(awayScore),
    tennisGamesScore: tennisGamesScore == null ? null : text(tennisGamesScore),
    source,
  };
}

// Provider-specific completion checks for the future archive. These helpers do not
// affect the live feed; unknown statuses are deliberately treated as non-final.
function normalizedStatus(value) {
  return String(value ?? "").trim().toUpperCase();
}

export function isFinalFootballStatus(status) {
  return ["FT", "AET", "PENS"].includes(normalizedStatus(status));
}

export function isFinalNhlStatus(status) {
  return ["FT", "AOT", "AP"].includes(normalizedStatus(status));
}

// SportStatsAPI documents raw "Finished" and normalized final status codes.
// Unknown KHL statuses remain non-final.
export function isFinalKhlStatus(status) {
  return ["finished", "final", "final_overtime", "final_penalties"].includes(String(status ?? "").trim().toLowerCase());
}

export function isFinalTennisStatus(status) {
  return String(status ?? "").trim().toLowerCase() === "completed";
}

const TENNIS_REFRESH_INTERVAL_MS = 30 * 60 * 1000;

export function shouldRunTennisRefresh(lastAttemptAt, now = Date.now()) {
  const lastAttempt = Date.parse(String(lastAttemptAt ?? ""));
  const nowMs = typeof now === "number" ? now : Date.parse(String(now));
  if (!Number.isFinite(lastAttempt) || !Number.isFinite(nowMs)) return true;
  return nowMs - lastAttempt >= TENNIS_REFRESH_INTERVAL_MS;
}

// Validate the documented Live Tennis archive score shape without flattening sets/games.
export function normalizeTennisArchiveScore(score) {
  const validCount = (value) => value !== null && value !== undefined && String(value).trim() !== "" && Number.isInteger(Number(value)) && Number(value) >= 0;
  const sets = score?.sets;
  const games = score?.games;
  if (!Array.isArray(sets) || sets.length !== 2 || !sets.every(validCount)) return null;
  if (!Array.isArray(games) || games.length !== 2 || !games.every(Array.isArray)) return null;
  if (games[0].length === 0 || games[0].length !== games[1].length) return null;
  if (![...games[0], ...games[1]].every(validCount)) return null;
  return {
    sets: sets.map(Number),
    games: games.map((side) => side.map(Number)),
  };
}

export function hasValidFinalScore(homeScore, awayScore) {
  const valid = (value) => value !== null && value !== undefined &&
    String(value).trim() !== "" && Number.isFinite(Number(value)) && Number(value) >= 0;
  return valid(homeScore) && valid(awayScore);
}

export function normalizeFootball(payload) {
  return list(payload).map((m) => eventBase({
    id: `sportapi-football-${m.id}`,
    providerEventId: m.id,
    sport: SPORTS.football,
    league: m.league_name,
    startTime: m.kickoff_utc || m.datetime || m.date,
    status: m.status,
    homeName: m.home_team,
    awayName: m.away_team,
    homeScore: m.home_score,
    awayScore: m.away_score,
    source: "SportAPI.ai",
  })).filter(Boolean);
}

export function normalizeHockey(payload) {
  return list(payload).map((m) => eventBase({
    id: `sportapi-hockey-${m.id}`,
    providerEventId: m.id,
    sport: SPORTS.hockey,
    league: m.league?.name || m.league?.slug,
    startTime: m.start,
    status: m.status,
    homeName: m.home?.name,
    awayName: m.away?.name,
    homeScore: m.home?.score,
    awayScore: m.away?.score,
    source: "SportAPI.ai",
  })).filter(Boolean);
}

export function normalizeKhl(payload) {
  return list(payload).map((m) => {
    const startTime = m.start_at || m.start_time || m.start_date;
    const homeName = m.home_team?.display_name || m.home_team?.name;
    const awayName = m.away_team?.display_name || m.away_team?.name;
    const providerId = m.id ?? m.match_id ?? m.fixture_id ?? m.event_id;
    // Some SportStatsAPI responses omit a top-level ID; build a stable fallback.
    const fallbackId = [startTime, homeName, awayName].map((value) => text(value).trim()).join("|");
    return eventBase({
      id: `sportstats-khl-${providerId ?? fallbackId}`,
      providerEventId: providerId,
      sport: SPORTS.hockey,
      league: m.league_name || "КХЛ",
      startTime,
      status: m.status || m.status_code,
      homeName,
      awayName,
      homeScore: m.home_team?.score,
      awayScore: m.away_team?.score,
      source: "SportStatsAPI",
    });
  }).filter(Boolean);
}

export function normalizeTennis(payload) {
  return list(payload).map((m) => {
    const sets = m.score?.sets;
    const games = m.score?.games;
    const tennisGamesScore = Array.isArray(games) && games.length === 2 &&
      Array.isArray(games[0]) && Array.isArray(games[1]) &&
      games[0].length > 0 && games[0].length === games[1].length &&
      [...games[0], ...games[1]].every((value) => Number.isInteger(Number(value)) && Number(value) >= 0)
      ? games[0].map((homeGames, index) => `${homeGames}-${games[1][index]}`).join(", ")
      : null;
    return eventBase({
      id: `livetennis-${m.id}`,
      providerEventId: m.id,
      sport: SPORTS.tennis,
      league: m.tournament,
      startTime: m.scheduled_time || m.live_at,
      status: m.event_status ? `${m.status} · ${m.event_status}` : m.status,
      homeName: m.players?.p1?.name,
      awayName: m.players?.p2?.name,
      homeScore: Array.isArray(sets) ? sets[0] : null,
      awayScore: Array.isArray(sets) ? sets[1] : null,
      tennisGamesScore,
      source: "Live Tennis API",
    });
  }).filter(Boolean);
}

export function providerErrorMessage(error) {
  if (typeof error === "string" && error.trim()) return error;
  if (error && typeof error === "object") {
    return text(error.message || error.code, "Provider rejected request");
  }
  return "Provider rejected request";
}

async function providerJson(url, key, headerName) {
  const response = await fetch(url, {
    headers: { [headerName]: key, accept: "application/json" },
    signal: AbortSignal.timeout(12000),
  });
  let body = null;
  try {
    body = await response.json();
  } catch {
    // Keep the HTTP status as the primary diagnostic when a provider sends non-JSON.
  }
  if (!response.ok) {
    const detail = body?.detail || body?.message || body?.error;
    const message = detail ? providerErrorMessage(detail) : response.statusText;
    throw new Error(`Provider HTTP ${response.status}${message ? `: ${message}` : ""}`);
  }
  if (body?.success === false || body?.error) {
    throw new Error(text(body?.detail, providerErrorMessage(body.error)));
  }
  return body;
}

const BETBOOM_SPORT_SLUGS = {
  football: "football",
  tennis: "tennis",
  hockey: "ice-hockey",
};
const BETBOOM_REFRESH_INTERVAL_MS = 2 * 60 * 60 * 1000;

export function shouldRunBetBoomRefresh(lastAttemptAt, now = Date.now()) {
  const lastAttempt = Date.parse(String(lastAttemptAt ?? ""));
  const nowMs = typeof now === "number" ? now : Date.parse(String(now));
  if (!Number.isFinite(lastAttempt) || !Number.isFinite(nowMs)) return true;
  return nowMs - lastAttempt >= BETBOOM_REFRESH_INTERVAL_MS;
}

const BETBOOM_MAX_AGE_MS = 3 * 60 * 60 * 1000;

export function isBetBoomSnapshotFresh(updatedAt, now = Date.now()) {
  const updated = Date.parse(String(updatedAt ?? ""));
  const nowMs = typeof now === "number" ? now : Date.parse(String(now));
  if (!Number.isFinite(updated) || !Number.isFinite(nowMs)) return false;
  const age = nowMs - updated;
  return age >= 0 && age <= BETBOOM_MAX_AGE_MS;
}

// Saved odds remain displayable after becoming stale; freshness is a warning, not a filter.
export function hasBetBoomOddsSnapshot(snapshot) {
  return Array.isArray(snapshot?.matches) && snapshot.matches.length > 0;
}

function teamNameVariants(team) {
  if (typeof team === "string") return [team];
  if (!team || typeof team !== "object") return [];
  return [
    team.name,
    team.fullName,
    team.translations?.ru,
    team.translations?.en,
  ].filter((value) => typeof value === "string" && value.trim());
}

function normalizedTeamName(value) {
  return String(value ?? "").normalize("NFKD").toLowerCase()
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[^\p{L}\p{N}]/gu, "");
}

// NHL official team abbreviations. Scope these aliases to NHL on both feeds.
const NHL_TEAMS = [
  ["ANA", "Anaheim", "Ducks"], ["BOS", "Boston", "Bruins"], ["BUF", "Buffalo", "Sabres"],
  ["CAR", "Carolina", "Hurricanes"], ["CBJ", "Columbus", "Blue Jackets"],
  ["CGY", "Calgary", "Flames"], ["CHI", "Chicago", "Blackhawks"], ["COL", "Colorado", "Avalanche"],
  ["DAL", "Dallas", "Stars"], ["DET", "Detroit", "Red Wings"], ["EDM", "Edmonton", "Oilers"],
  ["FLA", "Florida", "Panthers"], ["LAK", "Los Angeles", "Kings"], ["MIN", "Minnesota", "Wild"],
  ["MTL", "Montreal", "Canadiens"], ["NJD", "New Jersey", "Devils"],
  ["NSH", "Nashville", "Predators"], ["NYI", "New York", "Islanders"], ["NYR", "New York", "Rangers"],
  ["OTT", "Ottawa", "Senators"], ["PHI", "Philadelphia", "Flyers"], ["PIT", "Pittsburgh", "Penguins"],
  ["SEA", "Seattle", "Kraken"], ["SJS", "San Jose", "Sharks"], ["STL", "St. Louis", "Blues"],
  ["TBL", "Tampa Bay", "Lightning"], ["TOR", "Toronto", "Maple Leafs"], ["UTA", "Utah", "Mammoth"],
  ["VAN", "Vancouver", "Canucks"], ["VGK", "Vegas", "Golden Knights"], ["WPG", "Winnipeg", "Jets"],
  ["WSH", "Washington", "Capitals"],
];
const NHL_TEAM_ALIASES = new Map(NHL_TEAMS.flatMap(([code, city, nickname]) =>
  [`${code} ${nickname}`, `${city} ${nickname}`].map(value => [normalizedTeamName(value), code])
));

function isNhlLeague(value) {
  const league = normalizedTeamName(value);
  return league === "nhl" || league === "nationalhockeyleague";
}

function teamMatchKeys(value, useNhlAliases) {
  const base = normalizedTeamName(value);
  if (!base) return [];
  const nhlCode = useNhlAliases && NHL_TEAM_ALIASES.get(base);
  return nhlCode ? [base, `nhl:${nhlCode}`] : [base];
}

const SUPPORTED_BOOKMAKERS = ["melbet", "pari", "marathon", "betboom", "pinnacle", "bet365"];
const BOOKMAKER_LABELS = {
  melbet: "Melbet",
  pari: "PARI",
  marathon: "Marathon",
  betboom: "BetBoom",
  pinnacle: "Pinnacle",
  bet365: "bet365",
};

export function normalizeBetBoomMatches(payload) {
  if (!Array.isArray(payload?.matches)) {
    throw new Error("API-Sport.ru returned an unexpected response: matches is not an array");
  }
  return payload.matches.map((match) => {
    const oddsByBookmaker = Object.fromEntries(
      SUPPORTED_BOOKMAKERS
        .filter((bookmaker) => match?.oddsBk?.[bookmaker])
        .map((bookmaker) => [bookmaker, match.oddsBk[bookmaker]])
    );
    const startTimestamp = Number(match?.startTimestamp);
    const homeNames = teamNameVariants(match?.homeTeam);
    const awayNames = teamNameVariants(match?.awayTeam);
    if (!Object.keys(oddsByBookmaker).length || !Number.isFinite(startTimestamp) ||
        !homeNames.length || !awayNames.length) return null;
    return {
      id: text(match.id),
      startTimestamp,
      homeNames,
      awayNames,
      oddsByBookmaker,
      // Backward-compatible field for existing tests and clients.
      betBoomOdds: oddsByBookmaker.betboom,
    };
  }).filter((match) => match && match.id);
}

function combinedBookmakerOdds(oddsByBookmaker) {
  const markets = {};
  const activeBookmakers = [];
  for (const bookmaker of SUPPORTED_BOOKMAKERS) {
    const odds = oddsByBookmaker?.[bookmaker];
    if (!odds || typeof odds.markets !== "object" || !odds.markets) continue;
    if (odds.isBettingActive !== false) activeBookmakers.push(bookmaker);
    for (const [marketKey, market] of Object.entries(odds.markets)) {
      if (!market || typeof market !== "object") continue;
      const name = market.name && typeof market.name === "object" ? market.name : {};
      const label = name.ru || name.en || marketKey;
      markets[`${bookmaker}:${marketKey}`] = {
        ...market,
        name: {
          ...name,
          ru: `${BOOKMAKER_LABELS[bookmaker]} · ${label}`,
        },
      };
    }
  }
  if (!Object.keys(oddsByBookmaker || {}).some((key) => SUPPORTED_BOOKMAKERS.includes(key))) return null;
  return {
    isBettingActive: activeBookmakers.length > 0,
    bookmakers: Object.keys(oddsByBookmaker || {}).filter((key) => SUPPORTED_BOOKMAKERS.includes(key)),
    markets,
  };
}

export function mergeBetBoomOdds(events = [], oddsMatches = []) {
  if (!events.length || !oddsMatches.length) return events;
  // Keep the sides ordered. Index each normalized home alias once per record.
  const byHome = new Map();
  for (const match of oddsMatches) {
    if (!Array.isArray(match?.homeNames) || !Array.isArray(match.awayNames)) continue;
    const useNhlAliases = isNhlLeague(match.league) &&
      Boolean(match.oddsByBookmaker?.bet365?.markets?.match_winner);
    const homes = new Set(match.homeNames.flatMap(value => teamMatchKeys(value, useNhlAliases)));
    const away = new Set(match.awayNames.flatMap(value => teamMatchKeys(value, useNhlAliases)));
    const entry = { match, away };
    for (const home of homes) {
      if (!home) continue;
      if (!byHome.has(home)) byHome.set(home, []);
      byHome.get(home).push(entry);
    }
  }
  return events.map((event) => {
    const useNhlAliases = event.sport === SPORTS.hockey && isNhlLeague(event.league);
    const home = teamMatchKeys(event.homeName, useNhlAliases);
    const away = teamMatchKeys(event.awayName, useNhlAliases);
    const eventTime = Date.parse(String(event.startTime ?? ""));
    if (!home.length || !away.length || !Number.isFinite(eventTime)) return event;
    const candidates = new Set(home.flatMap(key => byHome.get(key) || []));
    let candidate;
    for (const entry of candidates) {
      if (away.some(key => entry.away.has(key)) && Math.abs(entry.match.startTimestamp - eventTime) <= 3 * 60 * 60 * 1000) {
        if (candidate) return event; // Ambiguous match: omit prices.
        candidate = entry.match;
      }
    }
    if (!candidate) return event;
    const oddsByBookmaker = candidate.oddsByBookmaker ||
      (candidate.betBoomOdds ? { betboom: candidate.betBoomOdds } : {});
    const combinedOdds = combinedBookmakerOdds(oddsByBookmaker);
    return combinedOdds ? { ...event, betBoomOdds: combinedOdds } : event;
  });
}

function oddsFailureCode(error) {
  const message = String(error ?? "");
  const http = /^Provider HTTP ([45]\d{2})\b/.exec(message);
  if (http) return "http_" + http[1];
  if (/timeout|timed out/i.test(message)) return "timeout";
  if (/quota|rate limit|лимит/i.test(message)) return "quota";
  if (/matches is not an array/.test(message)) return "invalid_payload";
  if (/too large|size limit/i.test(message)) return "size_limit";
  return "unknown";
}

async function dataHealth(env) {
  let archive = "not_configured";
  let archiveLatest = null;
  let archiveCounts = [];
  if (env.DB) {
    try {
      const row = await env.DB.prepare("SELECT 1 AS present FROM matches LIMIT 1").first();
      archive = row ? "populated" : "empty";
      if (row && env.D1_ARCHIVE_ENABLED === "true") {
        archiveCounts = (await env.DB.prepare(
          "SELECT sport, count(*) AS games, min(start_time_utc) AS earliest, max(start_time_utc) AS latest, max(completed_at) AS saved FROM matches GROUP BY sport"
        ).all()).results;
        archiveLatest = archiveCounts.map(r => r.saved).sort().pop() ?? null;
      }
    } catch { archive = "unavailable"; }
  }
  let odds = { state: "not_configured" };
  if (env.SPORT_DATA && (env.MOVIODDS_API_KEY || env.APISPORT_API_KEY)) {
    try {
      const [attempt, status] = await Promise.all([
        env.SPORT_DATA.get(env.MOVIODDS_API_KEY ? "meta:movi:last-attempt-at" : "meta:betboom:last-attempt-at"),
        env.SPORT_DATA.get(env.MOVIODDS_API_KEY ? "meta:movi:last-status" : "meta:betboom:last-status", "json"),
      ]);
      const valid = value => typeof value === "string" && Number.isFinite(Date.parse(value))
        ? new Date(value).toISOString() : null;
      const lastAttempt = valid(attempt);
      const checkedAt = valid(status?.checkedAt);
      const pending = lastAttempt && (!checkedAt || Date.parse(lastAttempt) > Date.parse(checkedAt));
      const state = pending ? "no_result" : !checkedAt ? "unknown" :
        !status.ok ? "failed" : !isBetBoomSnapshotFresh(checkedAt) ? "stale" : "ok";
      odds = { state, provider: env.MOVIODDS_API_KEY ? "MoviOdds" : "API-Sport.ru", lastAttempt, checkedAt,
        errors: (status?.errors ?? []).map(oddsFailureCode),
        updated: (status?.updated ?? []).filter(item => Object.hasOwn(SPORTS, item?.sport))
          .map(({ sport, count }) => ({ sport, count: Number.isSafeInteger(count) ? count : null })),
      };
    } catch { odds = { state: "unavailable" }; }
  }
  return json({ archive, archiveLatest, archiveCounts, archiveEnabled: env.D1_ARCHIVE_ENABLED === "true", odds }, 200,
    { "cache-control": "public, max-age=60" });
}

async function refreshConfiguredOdds(env, scheduledTime = Date.now()) {
  return env.MOVIODDS_API_KEY ? refreshMoviOdds(env, scheduledTime) : refreshBetBoomOdds(env, scheduledTime);
}

async function refreshBetBoomOdds(env, scheduledTime = Date.now()) {
  if (!env.APISPORT_API_KEY || !env.SPORT_DATA) return;
  const checkedAt = new Date(scheduledTime).toISOString();
  try {
    const lastAttemptAt = await env.SPORT_DATA.get("meta:betboom:last-attempt-at");
    if (!shouldRunBetBoomRefresh(lastAttemptAt, Date.parse(checkedAt))) return;
    await env.SPORT_DATA.put("meta:betboom:last-attempt-at", checkedAt, { expirationTtl: 10800 });
    const dateFrom = moscowDate(0);
    const dateTo = moscowDate(1);
    const results = await Promise.allSettled(Object.entries(BETBOOM_SPORT_SLUGS).map(async ([sport, slug]) => {
      const params = new URLSearchParams({
        date_from: dateFrom,
        date_to: dateTo,
        with_bk_odds: "true",
        bookmaker_ids: SUPPORTED_BOOKMAKERS.filter(b => b !== "bet365").join(","),
        view: "odds",
        exclude_amateur: "true",
        tz: "Europe/Moscow",
      });
      const payload = await providerJson(
        `https://api.api-sport.ru/v2/${slug}/matches?${params.toString()}`,
        env.APISPORT_API_KEY,
        "Authorization"
      );
      const matches = normalizeBetBoomMatches(payload);
      await env.SPORT_DATA.put(`odds:${sport}`, JSON.stringify({
        matches,
        source: "API-Sport.ru · несколько букмекеров",
        updatedAt: checkedAt,
        message: null,
      }), { expirationTtl: 2592000 });
      return { sport, count: matches.length };
    }));
    const failures = results.filter((result) => result.status === "rejected")
      .map((result) => providerErrorMessage(result.reason));
    await env.SPORT_DATA.put("meta:betboom:last-status", JSON.stringify({
      ok: failures.length === 0,
      checkedAt,
      updated: results.filter((result) => result.status === "fulfilled").map((result) => result.value),
      errors: failures,
    }), { expirationTtl: 21600 });
  } catch (error) {
    await env.SPORT_DATA.put("meta:betboom:last-status", JSON.stringify({
      ok: false,
      checkedAt,
      errors: [providerErrorMessage(error)],
    }), { expirationTtl: 21600 });
  }
}


// Keep today's half-hour updates. At :30 reuse the tomorrow slot for
// one previous UTC date. At :00 and on manual refresh keep tomorrow.
export function currentSeasonStart(now = Date.now()) {
  const d = new Date(now);
  return new Date(Date.UTC(d.getUTCFullYear() - (d.getUTCMonth() < 6 ? 1 : 0), 6, 1)).toISOString().slice(0,10);
}

function historyKey(sport) { return "meta:history:season-cursor:" + sport; }

export async function historyDate(env, sport, scheduledTime) {
  const d = new Date(scheduledTime);
  const today = new Date(Number.isFinite(d.getTime()) ? d.getTime() : Date.now()).toISOString().slice(0,10);
  if (!env.DB || env.D1_ARCHIVE_ENABLED !== "true" || !env.SPORT_DATA ||
      !Number.isFinite(d.getTime()) || d.getUTCMinutes() !== 30)
    return shiftDay(today,1);
  if (d.getUTCHours() % 8 === 0) return shiftDay(today,-1);
  const start = currentSeasonStart(d.getTime());
  const newest = shiftDay(today,-2);
  if (newest < start) return shiftDay(today,-1);
  let saved;
  try { saved = await env.SPORT_DATA.get(historyKey(sport)); }
  catch { return shiftDay(today,-1); }
  const valid = typeof saved === "string" && /^\d{4}-\d{2}-\d{2}$/.test(saved) &&
    Number.isFinite(Date.parse(saved)) && new Date(saved).toISOString().slice(0,10) === saved;
  return valid && saved >= start && saved <= newest ? saved : newest;
}

function shiftDay(day, offset) {
  return new Date(Date.parse(day) + offset * 86400000).toISOString().slice(0,10);
}

export async function advanceHistory(env, sport, day, scheduledTime, fetched, archived) {
  const d = new Date(scheduledTime);
  if (!env.DB || env.D1_ARCHIVE_ENABLED !== "true" || !env.SPORT_DATA ||
      !Number.isFinite(d.getTime()) || d.getUTCMinutes() !== 30 || d.getUTCHours() % 8 === 0 ||
      !fetched || !archived) return;
  const today = d.toISOString().slice(0,10);
  if (day >= shiftDay(today,-1) || day < currentSeasonStart(d.getTime())) return;
  try { await env.SPORT_DATA.put(historyKey(sport), shiftDay(day,-1)); }
  catch { console.error("History cursor write failed", sport); }
}

export async function restoreRecent(env, sport, snapshot) {
  if (!env.DB || env.D1_ARCHIVE_ENABLED !== "true" || !["football","hockey"].includes(sport)) return snapshot;
  try {
    const { results } = await env.DB.prepare(
      `SELECT source,provider_event_id,league,start_time_utc,status,home_name,away_name,home_score,away_score
       FROM matches WHERE sport = ? AND start_time_utc >= ? AND start_time_utc < ?
       AND (sport = 'hockey' OR start_time_utc >= ? OR league IN
            ('English Premier League','Premier League (England)','Premier League','Spanish La Liga',
             'La Liga','Italian Serie A','German Bundesliga','French Ligue 1'))
       ORDER BY CASE WHEN sport = 'football' AND league IN
            ('English Premier League','Premier League (England)','Premier League','Spanish La Liga',
             'La Liga','Italian Serie A','German Bundesliga','French Ligue 1') THEN 0 ELSE 1 END,
             start_time_utc DESC LIMIT 2000`
    ).bind(sport, currentSeasonStart(), new Date().toISOString(), utcDate(-21)).all();
    const events = new Map(snapshot.events.map(e => [e.id, e]));
    for (const r of results) {
      const khl = r.source === "SportStatsAPI";
      if (!khl && r.source !== "SportAPI.ai") continue;
      const pid = r.provider_event_id?.replace(/^nhl:/, "");
      if (!pid && !khl) continue;
      const id = khl ? "sportstats-khl-" + (pid || [r.start_time_utc,r.home_name,r.away_name].join("|"))
        : "sportapi-" + sport + "-" + pid;
      const event = eventBase({id, providerEventId: pid, sport: SPORTS[sport], league: r.league,
        startTime: r.start_time_utc, status: r.status, homeName: r.home_name, awayName: r.away_name,
        homeScore: r.home_score, awayScore: r.away_score, source: r.source});
      const existing = events.get(id);
      // A stale scheduled/live snapshot must not hide a historical final.
      if (event && (!existing || (existing.startTime === event.startTime &&
          existing.homeName === event.homeName && existing.awayName === event.awayName &&
          !/^(FT|AET|PENS|AP|AOT|finished|final.*)$/i.test(existing.status)))) events.set(id, event);
    }
    return { ...snapshot, events: [...events.values()] };
  } catch {
    console.error("D1 recent archive read failed");
    return snapshot;
  }
}


async function archiveFeedIfEnabled(env, events) {
  if (env.D1_ARCHIVE_ENABLED !== "true") return false;
  if (!env.DB) {
    console.error("D1 archive is enabled but DB binding is missing");
    return false;
  }
  try {
    const result = await archiveFootballAndHockeyFeed(env.DB, events);
    if (result.accepted || result.rejected) {
      console.log("D1 archive batch", JSON.stringify(result));
    }
    return true;
  } catch (error) {
    console.error("D1 archive write failed", providerErrorMessage(error));
    return false;
  }
}

async function saveSnapshot(env, sport, events, sources, errors) {
  if (!env.SPORT_DATA) throw new Error("KV binding SPORT_DATA is not configured");
  const snapshot = {
    events: [...new Map(events.map((event) => [event.id, event])).values()]
      .sort((a, b) => a.startTime.localeCompare(b.startTime)),
    source: sources.join(" + "),
    updatedAt: new Date().toISOString(),
    message: errors.length ? `Часть данных недоступна: ${errors.join("; ")}` : null,
  };
  await env.SPORT_DATA.put(`events:${sport}`, JSON.stringify(snapshot), { expirationTtl: 21600 });
  return snapshot;
}

// Replace only dates successfully fetched. Events from failed dates remain available.
export function mergeDailyEvents(previousEvents = [], freshEvents = [], replacedDates = []) {
  const replaced = new Set(replacedDates);
  const retained = previousEvents.filter((event) =>
    !replaced.has(String(event.startTime || "").slice(0, 10))
  );
  return [...new Map([...retained, ...freshEvents].map((event) => [event.id, event])).values()]
    .sort((a, b) => a.startTime.localeCompare(b.startTime));
}

// Recover pre-archive SportAPI finals once, without overwriting corrected scores.
export async function importCachedFinals(env, sport, events) {
  if (env.D1_ARCHIVE_ENABLED !== "true" || !env.DB || !events?.length || !["football","hockey"].includes(sport)) return;
  const marker = "meta:archive:import-v1:" + sport;
  if (await env.SPORT_DATA.get(marker)) return;
  const now = new Date().toISOString();
  const candidates = [];
  for (const e of events) {
    if (e?.source !== "SportAPI.ai" || e.sport !== SPORTS[sport] || !(Date.parse(e.startTime) < Date.parse(now))) continue;
    const id = /^sportapi-(football|hockey)-([0-9]+)$/.exec(e.id);
    if (!id || id[1] !== sport || (e.providerEventId != null && String(e.providerEventId) !== id[2])) continue;
    candidates.push({...e, providerEventId: (sport === "hockey" ? "nhl:" : "") + id[2]});
  }
  const result = await archiveCompletedMatches(env.DB, candidates, now, true);
  if (result.accepted) await env.SPORT_DATA.put(marker, now);
}

async function persistDailySnapshot(env, sport, freshEvents, successfulDates, errors) {
  const key = `events:${sport}`;
  const previous = await env.SPORT_DATA.get(key, "json");

  try { await importCachedFinals(env, sport, previous?.events); }
  catch { console.error("Cached archive import failed", sport); }

  // If every request failed, do not rewrite the snapshot: preserve its original timestamp
  // and let its existing TTL expire naturally instead of making stale data look fresh.
  if (successfulDates.length === 0) {
    if (!previous) await saveSnapshot(env, sport, [], ["SportAPI.ai"], errors);
    return;
  }

  const merged = mergeDailyEvents(previous?.events || [], freshEvents, successfulDates);
  await saveSnapshot(env, sport, merged, ["SportAPI.ai"], errors);
}

function utcDate(offsetDays = 0) {
  const date = new Date(Date.now() + offsetDays * 86400000);
  return date.toISOString().slice(0, 10);
}

function moscowDate(offsetDays = 0) {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Moscow",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(new Date(Date.now() + offsetDays * 86400000));
  const values = Object.fromEntries(parts.map((part) => [part.type, part.value]));
  return `${values.year}-${values.month}-${values.day}`;
}

async function refreshFootball(env, scheduledTime) {
  if (!env.SPORTAPI_KEY) return;
  const date = await historyDate(env, "football", scheduledTime);
  const dates = [utcDate(0), date];
  const results = await Promise.allSettled(dates.map((date) =>
    providerJson(`https://sportapi.ai/api/fixtures/date/${date}`, env.SPORTAPI_KEY, "X-Api-Key")
  ));
  const events = [];
  const errors = [];
  const successfulDates = [];
  results.forEach((result, index) => {
    if (result.status === "fulfilled") {
      successfulDates.push(dates[index]);
      events.push(...normalizeFootball(result.value));
    } else {
      errors.push(result.reason?.message || "ошибка SportAPI.ai");
    }
  });
  const archived = await archiveFeedIfEnabled(env, events);
  await advanceHistory(env, "football", date, scheduledTime, results[1].status === "fulfilled", archived);
  await persistDailySnapshot(env, "football",
    date < dates[0] ? events.filter(e => e.startTime.slice(0,10) >= dates[0]) : events,
    successfulDates.filter(d => d >= dates[0]), errors);
}

async function refreshHockey(env, scheduledTime) {
  if (!env.SPORTAPI_KEY) return;
  const date = await historyDate(env, "hockey", scheduledTime);
  const dates = [utcDate(0), date];
  const results = await Promise.allSettled(dates.map((date) =>
    providerJson(`https://sportapi.ai/api/hockey/games/date/${date}?league=nhl`, env.SPORTAPI_KEY, "X-Api-Key")
  ));
  const events = [];
  const errors = [];
  const successfulDates = [];
  results.forEach((result, index) => {
    if (result.status === "fulfilled") {
      successfulDates.push(dates[index]);
      events.push(...normalizeHockey(result.value));
    } else {
      errors.push(result.reason?.message || "ошибка SportAPI.ai");
    }
  });
  const archived = await archiveFeedIfEnabled(env, events);
  await advanceHistory(env, "hockey", date, scheduledTime, results[1].status === "fulfilled", archived);
  await persistDailySnapshot(env, "hockey",
    date < dates[0] ? events.filter(e => e.startTime.slice(0,10) >= dates[0]) : events,
    successfulDates.filter(d => d >= dates[0]), errors);
}

export function isKhlScheduledRefreshDue(scheduledTime) {
  const date = new Date(scheduledTime);
  return Number.isFinite(date.getTime()) && date.getUTCMinutes() === 0;
}

// Shared one-hour throttle for scheduled AND manual refreshes; manual requests cannot bypass the Free-plan guard.
export function shouldRunKhlRefresh(lastAttemptAt, now = Date.now()) {
  const lastAttempt = Date.parse(String(lastAttemptAt ?? ""));
  const nowMs = typeof now === "number" ? now : Date.parse(String(now));
  if (!Number.isFinite(lastAttempt) || !Number.isFinite(nowMs)) return true;
  return nowMs - lastAttempt >= 60 * 60 * 1000;
}

export const KHL_LOOKAHEAD_DAYS = 7;

export function getKhlQueryDateRange(now = new Date()) {
  const start = new Date(now);
  if (!Number.isFinite(start.getTime())) throw new Error("invalid_khl_query_date");
  const end = new Date(start);
  end.setUTCDate(end.getUTCDate() + KHL_LOOKAHEAD_DAYS);
  return {
    from: start.toISOString().slice(0, 10),
    to: end.toISOString().slice(0, 10),
  };
}

async function refreshKhl(env) {
  if (!env.SPORTSTATS_API_KEY || !env.SPORT_DATA) return;
  const checkedAt = new Date().toISOString();
  try {
    const lastAttemptAt = await env.SPORT_DATA.get("meta:khl:last-attempt-at");
    if (!shouldRunKhlRefresh(lastAttemptAt, Date.parse(checkedAt))) return;
    // Record attempts before the provider call, including failed attempts.
    await env.SPORT_DATA.put("meta:khl:last-attempt-at", checkedAt, { expirationTtl: 7200 });
    const { from, to } = getKhlQueryDateRange(new Date(checkedAt));
    const url = "https://api.sportstatsapi.com/api/v1/hockey/matches?league_id=l49c&date_from=" + from + "&date_to=" + to + "&future=true&limit=100";
    const payload = await providerJson(url, "Bearer " + env.SPORTSTATS_API_KEY, "Authorization");
    const events = normalizeKhl(payload);
    const meta = payload?.meta || {};
    const snapshot = {
      events,
      source: "SportStatsAPI (КХЛ)",
      updatedAt: checkedAt,
      message: null,
    };
    await env.SPORT_DATA.put("events:hockey:khl", JSON.stringify(snapshot), { expirationTtl: 21600 });
    await archiveFeedIfEnabled(env, events);
    await env.SPORT_DATA.put("events:hockey:khl:status", JSON.stringify({
      ok: true,
      checkedAt,
      eventCount: events.length,
      providerTotal: Number.isFinite(meta.total) ? meta.total : null,
      providerWarnings: Array.isArray(meta.warnings) ? meta.warnings : [],
      responseDataIsArray: Array.isArray(payload?.data),
      query: { leagueId: "l49c", dateFrom: from, dateTo: to, limit: 100 },
      error: null,
    }), { expirationTtl: 21600 });
  } catch (error) {
    // Keep the last good KHL events; store a safe diagnostic without exposing secrets.
    if (env.SPORT_DATA) {
      await env.SPORT_DATA.put("events:hockey:khl:status", JSON.stringify({
        ok: false,
        checkedAt,
        eventCount: null,
        error: error?.message || "Ошибка SportStatsAPI",
      }), { expirationTtl: 21600 });
    }
  }
}

async function refreshTennis(env, scheduledTime) {
  // Alternate live and upcoming lists to stay below the FREE 100-calls/day quota.
  const status = new Date(scheduledTime).getUTCMinutes() < 30 ? "live" : "upcoming";
  const checkedAt = new Date(scheduledTime).toISOString();
  const statusKey = "events:tennis:status";
  const saveStatus = async (value) => {
    if (env.SPORT_DATA) {
      await env.SPORT_DATA.put(statusKey, JSON.stringify(value), { expirationTtl: 21600 });
    }
  };

  if (!env.SPORT_DATA) {
    console.error("Tennis refresh failed: KV binding SPORT_DATA is not configured");
    return;
  }
  if (!env.LIVETENNISAPI_KEY) {
    await saveStatus({
      ok: false, configured: false, requestedStatus: status, checkedAt,
      eventCount: null, error: "Preview secret LIVETENNISAPI_KEY is not configured",
    });
    console.error("Tennis refresh skipped: LIVETENNISAPI_KEY is not configured");
    return;
  }

  // One shared throttle protects the free-plan quota from repeated manual refreshes.
  const lastAttemptAt = await env.SPORT_DATA.get("meta:tennis:last-attempt-at");
  if (!shouldRunTennisRefresh(lastAttemptAt, Date.parse(checkedAt))) {
    console.log("Tennis refresh skipped: minimum interval has not elapsed");
    return;
  }
  await env.SPORT_DATA.put("meta:tennis:last-attempt-at", checkedAt, { expirationTtl: 7200 });

  const url = `https://api.livetennisapi.com/api/public/v1/matches?status=${status}&limit=200`;
  try {
    const payload = await providerJson(url, env.LIVETENNISAPI_KEY, "X-API-Key");
    if (!Array.isArray(payload?.data)) {
      throw new Error("Live Tennis API returned an unexpected response: data is not an array");
    }
    const events = normalizeTennis(payload);
    const snapshot = {
      events, source: "Live Tennis API", updatedAt: checkedAt,
      message: events.length ? null : "Live Tennis API ответил успешно, но матчей в выбранной категории сейчас нет.",
    };
    await env.SPORT_DATA.put(`events:tennis:${status}`, JSON.stringify(snapshot), { expirationTtl: 21600 });
    await saveStatus({
      ok: true, configured: true, requestedStatus: status, checkedAt,
      eventCount: events.length, providerTotal: Number.isFinite(payload?.meta?.total) ? payload.meta.total : null,
      error: null,
    });
    console.log("Tennis refresh completed", JSON.stringify({ status, eventCount: events.length }));
  } catch (error) {
    const message = error?.message || "ошибка Live Tennis API";
    await saveStatus({
      ok: false, configured: true, requestedStatus: status, checkedAt,
      eventCount: null, error: message,
    });
    console.error("Tennis refresh failed", JSON.stringify({ status, error: message }));
    // Preserve the last good snapshot and its original TTL after provider failures.
  }
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: {
        "access-control-allow-origin": "*",
        "access-control-allow-methods": "GET, POST, OPTIONS",
        "access-control-allow-headers": "content-type, authorization",
      } });
    }
    if (url.pathname === "/admin" && request.method === "GET") {
      const page = `<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>SPORT MASTER AI</title><body style="font:16px sans-serif;max-width:420px;margin:40px auto;padding:16px"><h2>Ручное обновление данных</h2><p>Введите секретный ключ REFRESH_TOKEN, сохранённый в Cloudflare.</p><input id="token" type="password" autocomplete="off" placeholder="Секретный ключ" style="box-sizing:border-box;width:100%;padding:12px"><button id="run" style="margin-top:12px;padding:12px;width:100%">Запустить обновление</button><pre id="result" style="white-space:pre-wrap"></pre><script>document.getElementById('run').onclick=async()=>{const r=document.getElementById('result');r.textContent='Запуск...';try{const x=await fetch('/admin/refresh',{method:'POST',headers:{Authorization:'Bearer '+document.getElementById('token').value}});r.textContent=await x.text()}catch(e){r.textContent='Ошибка запроса: '+e.message}}</script></body></html>`;
      return new Response(page, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" } });
    }
    if (url.pathname === "/admin/archive/export" && request.method === "GET") {
      const page = `<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Экспорт архива — SPORT MASTER AI</title><body style="font:16px sans-serif;max-width:460px;margin:32px auto;padding:16px"><h2>Экспорт результатов в Excel</h2><p>Выгрузка читает только уже сохранённые записи D1. Новые запросы к спортивным API не выполняются.</p><label>Начало периода <input id="from" type="date" value="2025-12-10" style="display:block;width:100%;box-sizing:border-box;padding:10px;margin:6px 0 14px"></label><label>Конец периода <input id="to" type="date" value="2026-12-10" style="display:block;width:100%;box-sizing:border-box;padding:10px;margin:6px 0 14px"></label><label>REFRESH_TOKEN <input id="token" type="password" autocomplete="off" style="display:block;width:100%;box-sizing:border-box;padding:10px;margin:6px 0 14px"></label><button id="run" style="padding:12px;width:100%">Скачать Excel</button><pre id="result" style="white-space:pre-wrap"></pre><script>document.getElementById('run').onclick=async()=>{const out=document.getElementById('result');out.textContent='Подготовка файла...';try{const response=await fetch('/admin/archive/export',{method:'POST',headers:{'content-type':'application/json','authorization':'Bearer '+document.getElementById('token').value},body:JSON.stringify({from:document.getElementById('from').value,to:document.getElementById('to').value})});if(!response.ok){out.textContent=await response.text();return;}const counts=response.headers.get('x-archive-counts');const blob=await response.blob();const objectUrl=URL.createObjectURL(blob);const a=document.createElement('a');a.href=objectUrl;a.download='sport-master-ai-results.xls';a.click();URL.revokeObjectURL(objectUrl);out.textContent='Готово. Записей по видам спорта: '+(counts||'не указано')+'.';}catch(error){out.textContent='Ошибка: '+error.message;}}</script></body></html>`;
      return new Response(page, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" } });
    }
    if (url.pathname === "/admin/archive/export" && request.method === "POST") {
      if (!env.REFRESH_TOKEN || request.headers.get("authorization") !== `Bearer ${env.REFRESH_TOKEN}`) {
        return json({ error: "unauthorized" }, 401);
      }
      if (!env.DB) return json({ error: "archive_storage_not_configured" }, 503);
      let input;
      try { input = await request.json(); } catch { return json({ error: "invalid_json" }, 400); }
      try {
        const workbook = await createExcelArchive(env.DB, input.from, input.to);
        return new Response(workbook.xml, { status: 200, headers: {
          "content-type": "application/vnd.ms-excel; charset=utf-8",
          "content-disposition": 'attachment; filename="sport-master-ai-results.xls"',
          "cache-control": "no-store",
          "x-archive-counts": JSON.stringify(workbook.counts),
        } });
      } catch (error) {
        return json({ error: error?.message || "archive_export_failed" }, 400);
      }
    }
    if (url.pathname === "/admin/refresh") {
      if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
      if (!env.REFRESH_TOKEN || request.headers.get("authorization") !== `Bearer ${env.REFRESH_TOKEN}`) {
        return json({ error: "unauthorized" }, 401);
      }
      const tasks = [
        refreshFootball(env),
        refreshHockey(env),
        refreshKhl(env),
        refreshTennis(env, Date.now()),
        refreshConfiguredOdds(env, Date.now()),
      ];
      ctx.waitUntil(Promise.allSettled(tasks));
      return json({ status: "refresh_started", message: "Обновление данных запущено." }, 202);
    }
    if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);
    if (url.pathname === "/health/data") return dataHealth(env);
    if (url.pathname === "/health") {
      return json({ status: "ok", version: "0.1.0", storageConfigured: Boolean(env.SPORT_DATA), betBoomConfigured: Boolean(env.APISPORT_API_KEY), moviOddsConfigured: Boolean(env.MOVIODDS_API_KEY) });
    }
    if (url.pathname === "/v1/events") {
      const sport = url.searchParams.get("sport");
      if (!Object.hasOwn(SPORTS, sport)) return json({ error: "unsupported_sport", supported: Object.keys(SPORTS) }, 400);
      if (!env.SPORT_DATA) return json({ error: "storage_not_configured" }, 503);
      let snapshot;
      if (sport === "tennis") {
        const [live, upcoming, tennisStatus] = await Promise.all([
          env.SPORT_DATA.get("events:tennis:live", "json"),
          env.SPORT_DATA.get("events:tennis:upcoming", "json"),
          env.SPORT_DATA.get("events:tennis:status", "json"),
        ]);
        const parts = [live, upcoming].filter(Boolean);
        if (parts.length || tennisStatus) {
          snapshot = {
            events: [...new Map(parts.flatMap((part) => part.events || []).map((event) => [event.id, event])).values()]
              .sort((a, b) => a.startTime.localeCompare(b.startTime)),
            source: "Live Tennis API",
            updatedAt: parts.map((part) => part.updatedAt).sort().at(-1) || "—",
            message: [
              ...parts.map((part) => part.message).filter(Boolean),
              ...(tennisStatus && !tennisStatus.ok && tennisStatus.error ? [`Ошибка обновления тенниса: ${tennisStatus.error}`] : []),
            ].join("; ") || null,
            tennisStatus: tennisStatus ? {
              ok: tennisStatus.ok,
              configured: tennisStatus.configured,
              requestedStatus: tennisStatus.requestedStatus,
              checkedAt: tennisStatus.checkedAt,
              eventCount: tennisStatus.eventCount,
              error: tennisStatus.error || null,
            } : null,
          };
        }
      } else if (sport === "hockey") {
        const [nhl, khl, khlStatus] = await Promise.all([
          env.SPORT_DATA.get("events:hockey", "json"),
          env.SPORT_DATA.get("events:hockey:khl", "json"),
          env.SPORT_DATA.get("events:hockey:khl:status", "json"),
        ]);
        const parts = [nhl, khl].filter(Boolean);
        if (parts.length || khlStatus) {
          const messages = parts.map((part) => part.message).filter(Boolean);
          if (khlStatus && !khlStatus.ok && khlStatus.error) {
            messages.push(`КХЛ: SportStatsAPI — ${khlStatus.error}`);
          }
          snapshot = {
            events: [...new Map(parts.flatMap((part) => part.events || []).map((event) => [event.id, event])).values()]
              .sort((a, b) => a.startTime.localeCompare(b.startTime)),
            source: parts.map((part) => part.source).filter(Boolean).join(" + ") || "Источники хоккея",
            updatedAt: parts.map((part) => part.updatedAt).filter(Boolean).sort().at(-1) || "—",
            message: messages.join("; ") || null,
            khlStatus: khlStatus ? {
              ok: khlStatus.ok,
              checkedAt: khlStatus.checkedAt || null,
              eventCount: khlStatus.eventCount ?? null,
              providerTotal: khlStatus.providerTotal ?? null,
              providerWarnings: khlStatus.providerWarnings || [],
              responseDataIsArray: khlStatus.responseDataIsArray ?? null,
              query: khlStatus.query || null,
              error: khlStatus.error || null,
            } : null,
          };
        }
      } else {
        snapshot = await env.SPORT_DATA.get(`events:${sport}`, "json");
      }
      if (!snapshot) snapshot = { events: [], source: "Нет данных", updatedAt: "—", message: "Снимок данных ещё не получен." };
      if (snapshot?.events?.length) {
        const oddsSnapshot = await env.SPORT_DATA.get(env.MOVIODDS_API_KEY ? `odds:movi:${sport}` : `odds:${sport}`, "json");
        if (hasBetBoomOddsSnapshot(oddsSnapshot)) {
          snapshot = {
            ...snapshot,
            events: mergeBetBoomOdds(snapshot.events, oddsSnapshot.matches),
            oddsSource: oddsSnapshot.source || "API-Sport.ru · несколько букмекеров",
            oddsUpdatedAt: oddsSnapshot.updatedAt,
          };
        }
      }
      snapshot = await restoreRecent(env, sport, snapshot);
      return json(snapshot, 200, { "access-control-allow-origin": "*", "cache-control": "public, max-age=60" });
    }
    return json({ error: "not_found" }, 404);
  },

  async scheduled(controller, env, ctx) {
    const tasks = [
      refreshFootball(env, controller.scheduledTime),
      refreshHockey(env, controller.scheduledTime),
      ...(isKhlScheduledRefreshDue(controller.scheduledTime) ? [refreshKhl(env)] : []),
      refreshTennis(env, controller.scheduledTime),
      ...(env.MOVIODDS_API_KEY || new Date(controller.scheduledTime).getUTCMinutes() === 0 ? [refreshConfiguredOdds(env, controller.scheduledTime)] : []),
    ];
    ctx.waitUntil(Promise.allSettled(tasks));
  },
};
