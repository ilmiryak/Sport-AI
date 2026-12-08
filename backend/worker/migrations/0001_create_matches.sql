-- SPORT MASTER AI: durable normalized match archive
-- Apply only after a D1 database is created and explicitly bound to the Worker.
-- Raw provider payloads and API credentials must never be stored here.

CREATE TABLE IF NOT EXISTS matches (
  match_id TEXT PRIMARY KEY,
  sport TEXT NOT NULL CHECK (sport IN ('football', 'hockey', 'tennis')),
  league TEXT,
  start_time_utc TEXT NOT NULL,
  home_name TEXT NOT NULL,
  away_name TEXT NOT NULL,
  home_score TEXT,
  away_score TEXT,
  -- For tennis, store structured score details as JSON text in score_detail_json.
  score_detail_json TEXT,
  status TEXT NOT NULL,
  outcome TEXT,
  source TEXT NOT NULL,
  provider_event_id TEXT,
  first_seen_at TEXT NOT NULL,
  last_seen_at TEXT NOT NULL,
  completed_at TEXT,
  data_quality_flags TEXT NOT NULL DEFAULT '[]'
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_matches_source_provider_id
  ON matches(source, provider_event_id)
  WHERE provider_event_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_matches_sport_start
  ON matches(sport, start_time_utc);

CREATE INDEX IF NOT EXISTS idx_matches_sport_completed
  ON matches(sport, completed_at);

CREATE INDEX IF NOT EXISTS idx_matches_source_start
  ON matches(source, start_time_utc);
