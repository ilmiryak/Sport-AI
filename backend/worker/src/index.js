import { archiveFootballAndHockeyFeed } from "./archive.js";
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
function eventBase({ id, providerEventId, sport, league, startTime, status, homeName, awayName, homeScore, awayScore, source }) {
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
    return eventBase({
      id: `livetennis-${m.id}`,
      sport: SPORTS.tennis,
      league: m.tournament,
      startTime: m.scheduled_time || m.live_at,
      status: m.event_status ? `${m.status} · ${m.event_status}` : m.status,
      homeName: m.players?.p1?.name,
      awayName: m.players?.p2?.name,
      homeScore: Array.isArray(sets) ? sets[0] : null,
      awayScore: Array.isArray(sets) ? sets[1] : null,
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
  if (!response.ok) throw new Error(`Provider HTTP ${response.status}`);
  const body = await response.json();
  if (body?.success === false || body?.error) throw new Error(providerErrorMessage(body.error));
  return body;
}

// Optional, explicitly disabled-by-default durable archive. Uses only results already fetched.
async function archiveFeedIfEnabled(env, events) {
  if (env.D1_ARCHIVE_ENABLED !== "true") return;
  if (!env.DB) {
    console.error("D1 archive is enabled but DB binding is missing");
    return;
  }
  try {
    const result = await archiveFootballAndHockeyFeed(env.DB, events);
    if (result.accepted || result.rejected) {
      console.log("D1 archive batch", JSON.stringify(result));
    }
  } catch (error) {
    console.error("D1 archive write failed", providerErrorMessage(error));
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

async function persistDailySnapshot(env, sport, freshEvents, successfulDates, errors) {
  const key = `events:${sport}`;
  const previous = await env.SPORT_DATA.get(key, "json");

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

async function refreshFootball(env) {
  if (!env.SPORTAPI_KEY) return;
  const dates = [utcDate(0), utcDate(1)];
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
  await persistDailySnapshot(env, "football", events, successfulDates, errors);
  await archiveFeedIfEnabled(env, events);
}

async function refreshHockey(env) {
  if (!env.SPORTAPI_KEY) return;
  const dates = [utcDate(0), utcDate(1)];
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
  await persistDailySnapshot(env, "hockey", events, successfulDates, errors);
  await archiveFeedIfEnabled(env, events);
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

async function refreshKhl(env) {
  if (!env.SPORTSTATS_API_KEY || !env.SPORT_DATA) return;
  const checkedAt = new Date().toISOString();
  try {
    const lastAttemptAt = await env.SPORT_DATA.get("meta:khl:last-attempt-at");
    if (!shouldRunKhlRefresh(lastAttemptAt, Date.parse(checkedAt))) return;
    // Record attempts before the provider call, including failed attempts.
    await env.SPORT_DATA.put("meta:khl:last-attempt-at", checkedAt, { expirationTtl: 7200 });
    const from = utcDate(0);
    const to = utcDate(3);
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
  if (!env.LIVETENNISAPI_KEY) return;
  // Alternate live and upcoming lists to stay below the FREE 100-calls/day quota.
  const status = new Date(scheduledTime).getUTCMinutes() < 30 ? "live" : "upcoming";
  const url = `https://api.livetennisapi.com/api/public/v1/matches?status=${status}&limit=200`;
  try {
    const payload = await providerJson(url, env.LIVETENNISAPI_KEY, "X-API-Key");
    const events = normalizeTennis(payload);
    if (!env.SPORT_DATA) throw new Error("KV binding SPORT_DATA is not configured");
    const snapshot = { events, source: "Live Tennis API", updatedAt: new Date().toISOString(), message: null };
    await env.SPORT_DATA.put(`events:tennis:${status}`, JSON.stringify(snapshot), { expirationTtl: 21600 });
  } catch (error) {
    const message = error?.message || "ошибка Live Tennis API";
    const previous = env.SPORT_DATA ? await env.SPORT_DATA.get(`events:tennis:${status}`, "json") : null;
    // Keep the previous snapshot untouched. Rewriting it here would extend its TTL
    // and make old tennis data appear current during a prolonged provider outage.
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
      ];
      ctx.waitUntil(Promise.allSettled(tasks));
      return json({ status: "refresh_started", message: "Обновление данных запущено." }, 202);
    }
    if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);
    if (url.pathname === "/health") {
      return json({ status: "ok", version: "0.1.0", storageConfigured: Boolean(env.SPORT_DATA) });
    }
    if (url.pathname === "/v1/events") {
      const sport = url.searchParams.get("sport");
      if (!Object.hasOwn(SPORTS, sport)) return json({ error: "unsupported_sport", supported: Object.keys(SPORTS) }, 400);
      if (!env.SPORT_DATA) return json({ error: "storage_not_configured" }, 503);
      let snapshot;
      if (sport === "tennis") {
        const [live, upcoming] = await Promise.all([
          env.SPORT_DATA.get("events:tennis:live", "json"),
          env.SPORT_DATA.get("events:tennis:upcoming", "json"),
        ]);
        const parts = [live, upcoming].filter(Boolean);
        if (parts.length) {
          snapshot = {
            events: [...new Map(parts.flatMap((part) => part.events || []).map((event) => [event.id, event])).values()]
              .sort((a, b) => a.startTime.localeCompare(b.startTime)),
            source: "Live Tennis API",
            updatedAt: parts.map((part) => part.updatedAt).sort().at(-1) || "—",
            message: parts.map((part) => part.message).filter(Boolean).join("; ") || null,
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
      if (!snapshot) return json({ events: [], source: "Нет данных", updatedAt: "—", message: "Снимок данных ещё не получен." }, 200);
      return json(snapshot, 200, { "access-control-allow-origin": "*", "cache-control": "public, max-age=60" });
    }
    return json({ error: "not_found" }, 404);
  },

  async scheduled(controller, env, ctx) {
    const tasks = [
      refreshFootball(env),
      refreshHockey(env),
      ...(isKhlScheduledRefreshDue(controller.scheduledTime) ? [refreshKhl(env)] : []),
      refreshTennis(env, controller.scheduledTime),
    ];
    ctx.waitUntil(Promise.allSettled(tasks));
  },
};
