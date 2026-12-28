CREATE TABLE IF NOT EXISTS links (
 invitation TEXT PRIMARY KEY, device TEXT UNIQUE, expires INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS drives (
 device TEXT NOT NULL, id TEXT NOT NULL, created INTEGER NOT NULL, parts INTEGER NOT NULL,
 started TEXT NOT NULL, samples INTEGER NOT NULL, gps INTEGER NOT NULL,
 duration REAL NOT NULL, average_rpm REAL, max_coolant REAL, max_cvt REAL, max_oil REAL,
 complete INTEGER, PRIMARY KEY(device,id)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS drives_time ON drives(created);
CREATE TABLE IF NOT EXISTS pieces (
 device TEXT NOT NULL, id TEXT NOT NULL, seq INTEGER NOT NULL, digest TEXT NOT NULL, body BLOB NOT NULL,
 PRIMARY KEY(device,id,seq), FOREIGN KEY(device,id) REFERENCES drives(device,id) ON DELETE CASCADE
) WITHOUT ROWID;
