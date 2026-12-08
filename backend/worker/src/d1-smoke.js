function json(body, status = 200) {
  return Response.json(body, {
    status,
    headers: { "Cache-Control": "no-store" },
  });
}

function safeTokenEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let mismatch = 0;
  for (let i = 0; i < a.length; i++) mismatch |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return mismatch === 0;
}

export default {
  async fetch(request, env) {
    if (!env.DB) return json({ error: "d1_not_configured" }, 503);

    if (request.method === "GET" && new URL(request.url).pathname === "/") {
      try {
        const table = await env.DB
          .prepare("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1")
          .bind("matches")
          .first();
        if (!table) return json({ d1: "connected", matches_table: "missing" }, 500);
        return json({ d1: "connected", matches_table: "present", read_only: true });
      } catch {
        return json({ d1: "query_failed" }, 503);
      }
    }

    if (request.method !== "POST" || new URL(request.url).pathname !== "/run") {
      return json({ error: "not_found" }, 404);
    }

    const expected = env.D1_TEST_TOKEN;
    const supplied = request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "");
    if (!expected || !safeTokenEqual(supplied, expected)) {
      return json({ error: "unauthorized" }, 401);
    }

    const matchId = `d1-smoke-test-${crypto.randomUUID()}`;
    const now = new Date().toISOString();
    let inserted = false;
    let selected = false;
    let deleted = false;

    try {
      await env.DB.prepare(`
        INSERT INTO matches (
          match_id, sport, league, start_time_utc, home_name, away_name,
          home_score, away_score, score_detail_json, status, outcome, source,
          provider_event_id, first_seen_at, last_seen_at, completed_at, data_quality_flags
        ) VALUES (?, 'football', 'D1 integration test', ?, 'Test Home', 'Test Away',
          '2', '1', NULL, 'FT', NULL, 'integration-test',
          NULL, ?, ?, ?, '[]')
      `).bind(matchId, now, now, now, now).run();
      inserted = true;

      const row = await env.DB
        .prepare("SELECT match_id, home_name, away_name, home_score, away_score FROM matches WHERE match_id = ?")
        .bind(matchId)
        .first();
      selected = Boolean(row && row.match_id === matchId &&
        row.home_name === "Test Home" && row.away_name === "Test Away" &&
        row.home_score === "2" && row.away_score === "1");
      if (!selected) throw new Error("D1 read-back verification failed");
    } catch {
      // The finally block still attempts to remove the temporary row.
    } finally {
      if (inserted) {
        try {
          const result = await env.DB.prepare("DELETE FROM matches WHERE match_id = ?").bind(matchId).run();
          deleted = (result.meta?.changes ?? 0) === 1;
        } catch {
          deleted = false;
        }
      }
    }

    if (!inserted || !selected || !deleted) {
      return json({
        d1: "connected",
        insert: inserted ? "ok" : "failed",
        select: selected ? "ok" : "failed",
        delete: deleted ? "ok" : "failed",
        cleanup_required: inserted && !deleted,
      }, 500);
    }

    return json({
      d1: "connected",
      insert: "ok",
      select: "ok",
      delete: "ok",
      test_record_remaining: false,
    });
  },
};
