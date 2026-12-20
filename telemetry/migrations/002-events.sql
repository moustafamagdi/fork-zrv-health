ALTER TABLE readings ADD COLUMN event_id TEXT;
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

DELETE FROM reading_counts;
INSERT INTO reading_counts(kind,pid,label,n)
SELECT COALESCE(NULLIF(kind,''),'legacy'),pid,COALESCE(label,''),COUNT(*)
FROM readings GROUP BY COALESCE(NULLIF(kind,''),'legacy'),pid,COALESCE(label,'');
