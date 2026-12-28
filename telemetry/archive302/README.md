# Owner-paired recording archive

Use a dedicated D1 database for each environment. Never run schema.sql against the legacy telemetry or summary service. The app sends only completed original CSV projections with per-device consent. Consent does not import the archive. A single prior recording can be queued from its viewer. File completion requires a normal recorder close. If the OS kills a recording before close, review the local file and upload it manually. Do not remove or edit originals while pending. Retry after network interruption uses the committed contiguous prefix. If the file is changed or unsupported the local recording is retained.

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
