# 3.0.1 trip summary upload

This separate Worker does not migrate or alter the V2 database or Worker. No legacy raw payload is accepted. The old telemetry/MIGRATION.md applies to the separate diagnostic ingestion contract only.

After explicit opt-in, each installation generates a 256-bit bearer capability in device-only preferences excluded from backup. Its SHA-256 digest is the namespace. The server checks the binding on every request. This is open self-enrollment, not owner verification or proof of an official APK. A new identity can append to its own namespace. No public read, edit or delete endpoint exists. The old grant is never the credential. Revoking removes the local credential, pending and held files. Already transmitted rows expire separately. A leaked capability could still append until ingestion is paused. Do not log request bodies, headers or device credentials.

A new consent is required even for a pre-existing grant. Only numeric summary fields, UTC day and opaque event hash leave the phone. Legacy trip batches are projected to this format. Other batches stay on device as .rejected until explicit revocation. A duplicate is acknowledged only when the stored summary matches. No route, cost, diagnostic, raw sensor or free-text field is accepted. The app records a receipt only after acknowledgement. This is one-way sync, not a cloud restore service.

## Operation

Use the free Workers plan only. Run node --test telemetry/sync301/worker.test.mjs. Use cf d1 create --name for a separate empty staging database, then cf d1 query with schema.sql. Build the dependency-free module using node prepare.mjs stage <D1-uuid> in an isolated directory with the source files. Review cf deploy --prebuilt --dry-run before cf deploy --prebuilt. Run node smoke.mjs zrv-sync-stage with synthetic input. Use a distinct database and prod mode for zrv-sync-301. Never point this binding at the historical telemetry database. Each smoke run stores one synthetic summary.

Limits are 12 requests per installation and 30 overall per minute per location. The database enforces a separate 300 new summaries per UTC day across all installations. A full bucket delays retries, and open enrollment can cause contention. Free account quotas are shared. Monitor D1 and Workers usage. No automatic paid upgrades. Daily cleanup at 03:21 UTC deletes only rows older than 30 days from this dedicated database. Platform backup retention is separate.

To pause, deploy a 503 handler for POST to the same Worker and retain the scheduled handler and DB binding. Clients retain pending requests. Revert to the tested previous Worker version before reopening. Never roll back by deleting the database or replacing public APKs. Disable the disposable stage after testing.
