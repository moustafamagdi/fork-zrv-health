ALTER TABLE readings ADD COLUMN kind TEXT;
ALTER TABLE readings ADD COLUMN label TEXT;
ALTER TABLE readings ADD COLUMN decoded TEXT;
ALTER TABLE sessions ADD COLUMN kind TEXT;
ALTER TABLE sessions ADD COLUMN duration_s REAL;
ALTER TABLE sessions ADD COLUMN context_json TEXT;
