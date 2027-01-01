-- Opt-in owner-paired fuel receipts. Each correction is immutable; latest revision is the logical receipt.
CREATE TABLE IF NOT EXISTS fuel_receipts (
 device TEXT NOT NULL, id TEXT NOT NULL, revision INTEGER NOT NULL, received INTEGER NOT NULL,
 receipt TEXT NOT NULL, PRIMARY KEY(device,id,revision)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS fuel_received ON fuel_receipts(received);
CREATE VIEW IF NOT EXISTS latest_fuel_receipts AS
 SELECT r.device,r.id,r.revision,r.received,r.receipt FROM fuel_receipts r
 WHERE r.revision=(SELECT max(x.revision) FROM fuel_receipts x WHERE x.device=r.device AND x.id=r.id);
