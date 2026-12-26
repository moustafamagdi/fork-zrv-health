# Offline verification and controlled rollout

Run node --test telemetry/worker.test.mjs with Node 24. The fixtures use local SQLite. D1 staging and production require separate verification.

1. Stop intake and snapshot the database and Worker revision. Inspect PRAGMA table_info for sessions and readings. For an empty database run schema.sql alone.
2. For original tables missing all six columns in 001-expand.sql apply it once. Skip it on expanded databases. Stop on a partial layout. Apply 002-events.sql once only when event_id is absent and expansion complete. Verify schema_versions contains 1 and 2. Do not repeat ALTER statements. Restore the snapshot after a partial failure.
3. Run audit.sql. Review possible legacy duplicates separately without automatically deleting matching samples. The second result must be empty. Compare dashboard totals with the grouped raw query in audit.sql. Keep intake paused until the new Worker is active. The old Worker updates counters itself and would double count with triggers.
4. Exercise an overlapping retry and deletion in staging, then reopen intake. For rollback pause again, preserve new events separately, restore both snapshot and prior Worker and reconcile before reopening.

## Data handling

Opted-in uploads include random installation/session IDs, times, app and vehicle profile, settings, adapter category, sensor values and units, diagnostic replies and inferences. Optional records include trip summaries, fuel, service and cost data. Do not send VIN, coordinates, user labels or notes. Raw diagnostic bytes can still be identifying. Version 2 sessions use immutable reading IDs. Legacy clients receive accepted row counts in inserted. Only stored counts new rows.

Revocation discards local pending files. It does not delete server data. No automatic server expiry is configured. Set a retention period and deletion contact before rollout. To erase a verified installation, pause its intake, delete its readings, then sessions, then install by bound install_id in a database transaction. Verify absence and run audit.sql to reconcile counters. Apply the agreed retention period to snapshots too.

## V3 review branch security contract (not deployed)

The review APK is deliberately offline-first: it preserves the current consent grant and pending queue without uploading or recording new remote events. Users may revoke consent and delete the pending queue. The V2 Worker remains untouched. Do not activate remote sync until a separate staging deployment passes review and an authorized credential provisioning flow is implemented.

The V3 worker rejects ingestion unless an owner-provisioned installation ID maps to its *separate* SHA-256 bearer-key digest in the `INGEST_KEY_HASHES` secret and an `INGEST_RATE_LIMITER` binding authorizes the request. Never embed a reusable owner credential in the APK, derive a bearer credential from an installation ID, place tokens in URLs, or restore secrets from backups. Raw ECU bytes and unreviewed decoded text are discarded server-side. Configure a genuine retention and deletion process before enabling remote upload; no existing records are purged by this change. Measure actual D1 rows_written including indexes and triggers against the free-plan quota, and use aggregate/sampled values instead of indefinite raw telemetry. Do not upgrade the account to a paid plan.
