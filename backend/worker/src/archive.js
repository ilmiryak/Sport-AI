const FINAL_STATUSES = {
  football: new Set(["FT", "AET", "PENS"]),
  nhl: new Set(["FT", "AOT", "AP"]),
  khl: new Set(["finished", "final", "final_overtime", "final_penalties"]),
};
const TENNIS_OUTCOMES = new Set(["completed", "retired", "walkover", "default"]);

function clean(value) {
  return String(value ?? "").trim();
}

function validUtc(value) {
  const input = clean(value);
  const match = input.match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.\d{1,3})?Z$/);
  if (!match || !Number.isFinite(Date.parse(input))) return false;
  const [, year, month, day, hour, minute, second] = match.map(Number);
  const date = new Date(Date.UTC(year, month - 1, day, hour, minute, second));
  return date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 &&
    date.getUTCDate() === day && date.getUTCHours() === hour &&
    date.getUTCMinutes() === minute && date.getUTCSeconds() === second;
}

function validScore(value) {
  return value !== null && value !== undefined && clean(value) !== "" &&
    Number.isInteger(Number(value)) && Number(value) >= 0;
}

function validTennisScore(score) {
  const sets = score?.sets;
  const games = score?.games;
  const validCount = (value) => value !== null && value !== undefined &&
    clean(value) !== "" && Number.isInteger(Number(value)) && Number(value) >= 0;
  if (!Array.isArray(sets) || sets.length !== 2 || !sets.every(validCount)) return false;
  if (!Array.isArray(games) || games.length !== 2 || !games.every(Array.isArray)) return false;
  if (games[0].length === 0 || games[0].length !== games[1].length) return false;
  return [...games[0], ...games[1]].every(validCount);
}

function archiveSport(match) {
  const sport = clean(match?.sport).toLowerCase();
  const source = clean(match?.source).toLowerCase();
  if (sport === "football" || sport === "футбол") return "football";
  if (sport === "tennis" || sport === "теннис") return "tennis";
  if (sport === "nhl" || sport === "khl") return sport;
  if (sport === "hockey" || sport === "хоккей") {
    if (source.includes("sportstatsapi")) return "khl";
    if (source.includes("sportapi.ai")) return "nhl";
    return null;
  }
  return null;
}

function finalStatus(sport, status) {
  const value = clean(status);
  if (sport === "tennis") return value.toLowerCase() === "completed";
  if (sport === "khl") return FINAL_STATUSES.khl.has(value.toLowerCase());
  if (sport === "football" || sport === "nhl") return FINAL_STATUSES[sport].has(value.toUpperCase());
  return false;
}

function stableMatchId({ sport, source, providerEventId, league, startTime, homeName, awayName }) {
  const providerId = clean(providerEventId);
  if (providerId) return `${clean(source)}:${providerId}`;
  return [
    clean(source), clean(sport), clean(league), clean(startTime),
    clean(homeName), clean(awayName),
  ].join("|");
}

/**
 * Converts one provider result to the archive's normalized row.
 * Tennis callers must pass the complete provider score as scoreDetail and
 * the lifecycle outcome separately; simplified feed scores are not sufficient.
 */
export function buildArchiveRecord(match, now = new Date().toISOString()) {
  const providerSport = archiveSport(match);
  if (!match || !providerSport) return null;
  const status = clean(match.status);
  const source = clean(match.source);
  const startTime = clean(match.startTime);
  const homeName = clean(match.homeName);
  const awayName = clean(match.awayName);
  if (!source || !status || !finalStatus(providerSport, status)) return null;
  if (!validUtc(startTime) || !homeName || !awayName || !validUtc(now)) return null;

  let homeScore = match.homeScore;
  let awayScore = match.awayScore;
  let scoreDetailJson = null;
  let outcome = clean(match.outcome) || null;

  if (providerSport === "tennis") {
    const scoreDetail = match.scoreDetail;
    if (!validTennisScore(scoreDetail)) return null;
    // The provider exposes settlement outcome separately from lifecycle status.
    // Never infer a normal completed match when that field is absent.
    if (!TENNIS_OUTCOMES.has(outcome)) return null;
    homeScore = Number(scoreDetail.sets[0]);
    awayScore = Number(scoreDetail.sets[1]);
    scoreDetailJson = JSON.stringify({
      sets: scoreDetail.sets.map(Number),
      games: scoreDetail.games.map((side) => side.map(Number)),
    });
  } else if (!validScore(homeScore) || !validScore(awayScore)) {
    return null;
  }

  const identity = {
    sport: providerSport,
    source,
    providerEventId: match.providerEventId,
    league: clean(match.league) || null,
    startTime,
    homeName,
    awayName,
  };
  const qualityFlags = clean(match.providerEventId) ? [] : ["deterministic_fallback_id"];
  if (providerSport === "tennis" && outcome !== "completed") {
    qualityFlags.push(`non_standard_tennis_outcome:${outcome}`);
  }

  return {
    matchId: stableMatchId(identity),
    sport: providerSport === "nhl" || providerSport === "khl" ? "hockey" : providerSport,
    league: identity.league,
    startTimeUtc: startTime,
    homeName,
    awayName,
    homeScore: String(homeScore),
    awayScore: String(awayScore),
    scoreDetailJson,
    status,
    outcome,
    source,
    providerEventId: clean(match.providerEventId) || null,
    firstSeenAt: now,
    lastSeenAt: now,
    completedAt: now,
    dataQualityFlags: JSON.stringify(qualityFlags),
  };
}

const UPSERT_SQL = `
INSERT INTO matches (
  match_id, sport, league, start_time_utc, home_name, away_name,
  home_score, away_score, score_detail_json, status, outcome, source,
  provider_event_id, first_seen_at, last_seen_at, completed_at, data_quality_flags
) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
ON CONFLICT(match_id) DO UPDATE SET
  league = excluded.league,
  home_score = excluded.home_score,
  away_score = excluded.away_score,
  score_detail_json = excluded.score_detail_json,
  status = excluded.status,
  outcome = excluded.outcome,
  last_seen_at = excluded.last_seen_at,
  data_quality_flags = excluded.data_quality_flags
WHERE matches.home_score IS NOT excluded.home_score OR matches.away_score IS NOT excluded.away_score
   OR matches.status IS NOT excluded.status OR matches.score_detail_json IS NOT excluded.score_detail_json
   OR matches.outcome IS NOT excluded.outcome OR matches.league IS NOT excluded.league
`;

export async function archiveCompletedMatches(db, matches, now = new Date().toISOString(), insertOnly = false) {
  if (!db || typeof db.prepare !== "function" || typeof db.batch !== "function") {
    throw new Error("D1 binding DB is not configured");
  }
  if (!Array.isArray(matches)) throw new TypeError("matches must be an array");

  const records = matches.map((match) => buildArchiveRecord(match, now)).filter(Boolean);
  if (!records.length) return { accepted: 0, rejected: matches.length };

  const values = records.map((row) => [
    row.matchId, row.sport, row.league, row.startTimeUtc, row.homeName, row.awayName,
    row.homeScore, row.awayScore, row.scoreDetailJson, row.status, row.outcome, row.source,
    row.providerEventId, row.firstSeenAt, row.lastSeenAt, row.completedAt, row.dataQualityFlags,
  ]);
  const sql = insertOnly ? UPSERT_SQL.split("ON CONFLICT")[0] + " ON CONFLICT(match_id) DO NOTHING" : UPSERT_SQL;
  if (values.length <= 5) {
    await db.batch(values.map(row => db.prepare(sql).bind(...row)));
  } else {
    // One bound JSON array per block keeps large matchdays within the D1 query budget.
    const fields = values[0].map((_, i) => "json_extract(value, '$[" + i + "]')").join(",");
    const bulk = sql.replace(/VALUES \([^)]*\)/, "SELECT " + fields + " FROM json_each(?) WHERE 1");
    for (let i = 0; i < values.length; i += 100) {
      await db.batch([db.prepare(bulk).bind(JSON.stringify(values.slice(i, i + 100)))]);
    }
  }
  return { accepted: records.length, rejected: matches.length - records.length };
}

/**
 * Archive only football and hockey events from the existing provider feeds.
 * Tennis is intentionally excluded until completed-results access and retention
 * rights are confirmed. Provider event IDs are taken from the normalized feed ID.
 */
export async function archiveFootballAndHockeyFeed(db, matches, now = new Date().toISOString()) {
  const eligible = matches.filter((match) => {
    const sport = clean(match?.sport).toLowerCase();
    return ["football", "футбол", "hockey", "хоккей", "nhl", "khl"].includes(sport);
  }).map((match) => ({
    ...match,
    // SportAPI.ai uses independent numeric identifiers for football and NHL.
    providerEventId: archiveSport(match) === "nhl" && clean(match.providerEventId)
      ? "nhl:" + clean(match.providerEventId) : match.providerEventId ?? null,
  }));
  return archiveCompletedMatches(db, eligible, now);
}
