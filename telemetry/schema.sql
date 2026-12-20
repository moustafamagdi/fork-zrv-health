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
  inference_json TEXT, kind TEXT, duration_s REAL, context_json TEXT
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
  raw_hex TEXT, kind TEXT, label TEXT, decoded TEXT, event_id TEXT
);
CREATE INDEX IF NOT EXISTS idx_readings_session ON readings(session_id, ts);
CREATE INDEX IF NOT EXISTS idx_sessions_install ON sessions(install_id, started_at);
CREATE TABLE IF NOT EXISTS reading_counts (
  kind TEXT NOT NULL, pid TEXT NOT NULL, label TEXT NOT NULL, n INTEGER NOT NULL,
  PRIMARY KEY (kind, pid, label)
);
-- Redundant indexes dropped (each cost a write per inserted reading);
-- only idx_readings_session remains.
DROP INDEX IF EXISTS idx_readings_pid;
DROP INDEX IF EXISTS idx_readings_kind;
DROP INDEX IF EXISTS idx_readings_install;

CREATE UNIQUE INDEX IF NOT EXISTS idx_reading_event ON readings(session_id,event_id) WHERE event_id IS NOT NULL;
CREATE TRIGGER IF NOT EXISTS count_reading AFTER INSERT ON readings BEGIN
  INSERT INTO reading_counts(kind,pid,label,n)
  VALUES(COALESCE(NULLIF(NEW.kind,''),'legacy'),NEW.pid,COALESCE(NEW.label,''),1)
  ON CONFLICT(kind,pid,label) DO UPDATE SET n=n+1;
END;
CREATE TRIGGER IF NOT EXISTS uncount_reading AFTER DELETE ON readings BEGIN
  UPDATE reading_counts SET n=n-1 WHERE kind=COALESCE(NULLIF(OLD.kind,''),'legacy')
    AND pid=OLD.pid AND label=COALESCE(OLD.label,'');
  DELETE FROM reading_counts WHERE n=0 AND pid=OLD.pid AND label=COALESCE(OLD.label,'')
    AND kind=COALESCE(NULLIF(OLD.kind,''),'legacy');
END;
CREATE TABLE IF NOT EXISTS schema_versions(version INTEGER PRIMARY KEY);
INSERT OR IGNORE INTO schema_versions(version) VALUES (1),(2);
