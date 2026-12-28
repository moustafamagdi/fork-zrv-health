CREATE TABLE IF NOT EXISTS summaries(
 device TEXT NOT NULL, event TEXT NOT NULL, received INTEGER NOT NULL,
 summary TEXT NOT NULL, PRIMARY KEY(device,event)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS by_received ON summaries(received);
