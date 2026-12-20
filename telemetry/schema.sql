CREATE TABLE IF NOT EXISTS installs (
  install_id TEXT PRIMARY KEY,
  created_at TEXT NOT NULL,
  app_version TEXT,
  car_profile TEXT
);
CREATE TABLE IF NOT EXISTS sessions (
  session_id TEXT PRIMARY KEY,
  install_id TEXT NOT NULL REFERENCES installs(install_id),
  started_at TEXT NOT NULL,
  ended_at TEXT,
  cold_start INTEGER,
  ambient_c REAL,
  coolant_start_c REAL,
  app_version TEXT,
  car_profile TEXT,
  adapter TEXT,
  inference_json TEXT
);
CREATE TABLE IF NOT EXISTS readings (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  session_id TEXT NOT NULL REFERENCES sessions(session_id),
  install_id TEXT NOT NULL,
  ts TEXT NOT NULL,
  elapsed_s REAL,
  pid TEXT NOT NULL,
  value REAL,
  unit TEXT,
  raw_hex TEXT
);
CREATE INDEX IF NOT EXISTS idx_readings_session ON readings(session_id, ts);
CREATE INDEX IF NOT EXISTS idx_readings_install ON readings(install_id, ts);
CREATE INDEX IF NOT EXISTS idx_sessions_install ON sessions(install_id, started_at);
-- 2.10.0 expansion (apply once to existing DB; errors if columns exist are fine)
ALTER TABLE readings ADD COLUMN kind TEXT;
ALTER TABLE readings ADD COLUMN label TEXT;
ALTER TABLE readings ADD COLUMN decoded TEXT;
ALTER TABLE sessions ADD COLUMN kind TEXT;
ALTER TABLE sessions ADD COLUMN duration_s REAL;
ALTER TABLE sessions ADD COLUMN context_json TEXT;
CREATE INDEX IF NOT EXISTS idx_readings_pid ON readings(pid, ts);
CREATE INDEX IF NOT EXISTS idx_readings_kind ON readings(kind, ts);
