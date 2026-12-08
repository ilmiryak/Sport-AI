export default {
  async fetch(request, env) {
    if (request.method !== "GET") {
      return Response.json({ error: "method_not_allowed" }, { status: 405 });
    }

    if (!env.DB) {
      return Response.json({ d1: "not_configured" }, { status: 503 });
    }

    try {
      const result = await env.DB
        .prepare("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1")
        .bind("matches")
        .first();

      if (!result) {
        return Response.json({ d1: "connected", matches_table: "missing" }, { status: 500 });
      }

      return Response.json({
        d1: "connected",
        matches_table: "present",
        read_only: true
      });
    } catch {
      return Response.json({ d1: "query_failed" }, { status: 503 });
    }
  }
};
