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
  return /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,3})?Z$/.test(input) &&
    Number.isFinite(Date.parse(input));
}

function validScore(value) {
  return value !== null && value !== undefined && clean(value) !== "" &&
    Number.isFinite(Number(value)) && Number(value) >= 0;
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
  if (!match || !["football", "nhl", "khl", "tennis"].includes(match.sport)) return null;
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
    outcome = outcome || "completed";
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
    sport: match.sport,
    source,
    providerEventId: match.providerEventId,
    league: clean(match.league) || null,
    startTime,
    homeName,
    awayName,
  };
  const qualityFlags = clean(match.providerEventId) ? [] : ["deterministic_fallback_id"];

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
  completed_at = excluded.completed_at,
  data_quality_flags = excluded.data_quality_flags
`;

export async function archiveCompletedMatches(db, matches, now = new Date().toISOString()) {
  if (!db || typeof db.prepare !== "function" || typeof db.batch !== "function") {
    throw new Error("D1 binding DB is not configured");
  }
  if (!Array.isArray(matches)) throw new TypeError("matches must be an array");

  const records = matches.map((match) => buildArchiveRecord(match, now)).filter(Boolean);
  if (!records.length) return { accepted: 0, rejected: matches.length };

  const statements = records.map((row) => db.prepare(UPSERT_SQL).bind(
    row.matchId, row.sport, row.league, row.startTimeUtc, row.homeName, row.awayName,
    row.homeScore, row.awayScore, row.scoreDetailJson, row.status, row.outcome, row.source,
    row.providerEventId, row.firstSeenAt, row.lastSeenAt, row.completedAt, row.dataQualityFlags,
  ));
  await db.batch(statements);
  return { accepted: records.length, rejected: matches.length - records.length };
}function archiveSport(match) {
  const sport = clean(match?.sport).toLowerCase();
  const source = clean(match?.source).toLowerCase();
  if (sport === "football" || sport === "футбол") return "football";
  if (sport === "tennis" || sport === "теннис") return "tennis";
  if (sport === "nhl" || sport === "khl") return sport;
  if (sport === "hockey" || sport === "хоккей") {
    return source.includes("sportstatsapi") ? "khl" : "nhl";
  }
  return null;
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
    outcome = outcome || "completed";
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

