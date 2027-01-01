# Owner-paired recording archive

Use a dedicated D1 database for each environment. Never run schema.sql against the legacy telemetry or summary service. The app sends validated CSV projections with per-device consent. Version 3.0.4 adds best-effort checkpoints for paired devices. Consent does not import the archive. A single prior recording can be queued from its viewer. An interrupted recording is checked on the next app launch and queued under the original grant. An invalid or truncated recording may need manual recovery. Checkpoints are independent CSV slices with an extra Checkpoint column containing the recording start in milliseconds. Exclude these rows from trip counts. The raw list includes both forms. Use the recovery tool for complete drives. Do not remove or edit originals while pending. Retry after network interruption uses the committed contiguous prefix. If the file is changed or unsupported the local recording is retained.

## Connection diagnostics from 3.0.5

The optional numeric Link event column travels inside the existing compressed CSV projection. An event has a timestamp and elapsed seconds but no sensor values or coordinates. Exclude rows with a nonempty Link event from sample, gap and fuel calculations. Count them for archive integrity only. The archive samples field counts all CSV body rows. Earlier archives without this column still work. A checkpoint remains a slice of a recording.

| Code | Observation |
| --- | --- |
| 1 | Core data delayed |
| 2 | Engine link reinitialization requested |
| 3 | Retry wait |
| 4 | Adapter unavailable during retry |
| 5 | Waiting for ignition response |
| 6 | Fresh core readings resumed |
| 7 | Engine verification after CVT failed |
| 8 | Manual disconnect |
| 9 | Retry loop ended |
| 10 | Start of local session |
| 11 | Slow transmission request |
| 12 | Sustained motion with no engine replies, reconnect requested |
| 13 | Motion-triggered retry limit reached |

These are application observations. They do not establish a physical cause. Raw adapter commands, exception messages, adapter identity and the local diagnostic history are excluded from automatic upload. The local history is limited to 96 timestamped codes.

## Owner recovery from 3.0.4

Run PowerShell 7 with the read-only cf profile on the owner computer. Select a private output directory outside Git. The command creates a new file and refuses overwrite.

    ./telemetry/archive302/Export-Recovery.ps1 -Destination "$HOME/Downloads/Recovery.zip"

The default selection is the latest 25 available objects, up to 100 with -Limit. Each checkpoint counts as one object. Increase the selection to include the whole period. The exporter verifies the compressed chunks and full digest with Read-Archive.ps1. GPS is excluded unless -IncludeLocation is requested. Use -IncludeCheckpoints for emergency recovery of partial recordings only. Inspect the date range first. Missing pieces stay missing. Preserve the original archive and check for overlap before merging any recovered parts.

Transfer the ZIP privately and select My trips → Restore Cloudflare ZIP while disconnected. Review the preview. Only recordings are included. There is no pairing key, settings or summary history in this file. Re-pair a new installation separately. ZIP files are unencrypted, so protect them like the original CSVs. No public read endpoint or new Worker is required.

Each paired device attempts one segment every 1,500 rows when online, up to 24 attempts per UTC day. Each attempt is limited to two 96 KiB chunks. Busy or failed attempts defer to the normal final-file queue. The existing shared reservation limits of 128 chunks per UTC day and 2,500 active chunks still apply. Final files retry when quota permits. Free-tier capacity can be exhausted and is never an availability guarantee.

## Reading for the owner

Use PowerShell 7 and the read-only cf CLI profile zrv-trip-read. Run from the repository root. List the most recent 100 completed recordings. Select the relevant start time (phone local clock) and installation. Read only what the owner requested. Do not log identifiers, samples, coordinates, or credentials in source control.

    $list = ./telemetry/archive302/Read-Archive.ps1
    $list | Select-Object started,samples,duration,available
    $trip = $list | Where-Object available | Select-Object -First 1
    if ($trip) {
        ./telemetry/archive302/Read-Archive.ps1 -Device $trip.device -Id $trip.id | Measure-Object
    }

The reader verifies every compressed chunk and whole-file SHA-256 in memory before decompressing. It suppresses GPS columns by default. Only add -IncludeLocation if explicitly needed. Access to D1 is administrative and includes the underlying bytes. No public read endpoint exists. The archive is compressed, not end-to-end encrypted.

## Deployment and privacy

Test with node --test telemetry/archive302/worker.test.mjs and an isolated Android emulator. Create a dedicated D1 database via cf d1 create and apply schema.sql with cf d1 query. In an isolated deployment directory run node /path/to/prepare.mjs stage <database-uuid> with the real staging UUID. Review cf deploy --prebuilt --dry-run before cf deploy --prebuilt. Probe pairing, conflict and resume using synthetic check.mjs. Use prod mode and a distinct database for production. Verify the daily scheduled handler. To pause, deploy a 503 fetch handler with scheduled cleanup retained. Never erase the database as rollback.

Issue a random 12-byte single-use invitation via a secure local channel. Insert only the SHA-256 hex digest of its 24 lowercase hex characters in links.invitation with a short expiry in Unix seconds. The device creates its own separate 256-bit random bearer. The database binds the invitation to that device digest once. Revocation in the app forgets the local credential and queue. Administrators can revoke an affected device in links. Existing uploads expire separately. Do not log request headers or bodies. App secrets live in phone-only prefs, excluded from backups.

Limit each compressed upload to 128 chunks of 96 KiB, 128 newly reserved chunks per UTC day and 2500 active reserved chunks total (about 234 MiB payload). Each reattempt must present valid credentials. The server stores compressed bytes and verifies each part. The reader checks the overall digest. Free limits are shared across the account. Daily cleanup removes samples after 90 days from completion, incomplete parts after 90 days from creation, and metadata after 180 days. Platform backup retention is separate. A summary keeps the local start time, duration, sample count, average RPM and maximum recorded temperatures. Archive and 3.0.1 summary grants are independent.

## Candidate: separately consented fuel journal upload

The fuel journal remains local and independent of recording/summary consent. A paired owner must explicitly enable fuel sync, including existing records and their corrections. The app sends only typed receipt data (timestamp, pump litres, full/partial, actual odometer, optional fuel-only price and payment amount, estimated/paired distance and opaque coverage continuity), never a receipt image, card details, GPS, VIN, identity or arbitrary preference contents. Optional missing values remain absent. The owner can disable this choice independently and retain all phone receipts. A receipt is acknowledged by exact id, revision and content digest. A changed receipt is a new revision, not a new logical fill. The server rejects a stale revision or conflicting content with the same revision. It caps new revisions globally at 300 per UTC day and 15,000 retained rows, plus the archive's existing request limits. Each revision expires 180 days after receipt. Pausing fuel uploads retains exact acknowledgment markers locally for the same owner pairing. Re-enabling only sends unacknowledged or changed fills, not expired unchanged acknowledged copies; previously uploaded does not mean currently retained in the cloud. Revoking the entire archive pairing clears its markers and credentials. A later new pairing with explicit fuel backfill consent is a separate upload. No public read route or new billable resource is required. Cloud sync is one-way, not a restore mechanism.

For an existing archive database, apply only `migrations/001_fuel_receipts.sql` after a read-only backup/verification and in staging first. Verify existing links and drives unchanged, then deploy the matching worker before enabling the feature on phones. Do not deploy to the legacy or trip-summary database. The additional scheduled cleanup must be deployed only after the table exists.

Owner read-only query (filter to the intended paired installation and time window):
```sql
SELECT revision,received,receipt FROM latest_fuel_receipts
WHERE device=? ORDER BY json_extract(receipt,'$.at_ms');
```

Local test: `node --test telemetry/archive302/worker.test.mjs`. Android unit tests and a paired fake/staging endpoint test are required before release. Verify default-off after an in-place upgrade, explicit backfill, offline retry, duplicate receipt ACK, correction while uploading, same-revision conflict, consent revocation during a request, and unchanged local receipt history. Retention lifecycle: acknowledge a synthetic fill, age its cloud receipt 181 days and run cleanup, disable and re-enable fuel sync on the same pairing, confirm the unchanged receipt stays absent, then confirm a new fill and an edited revision upload. Verify revoking the archive clears markers only for that pairing and new pairing requires fresh explicit consent.
