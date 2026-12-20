# ZR-V Health

Android health tracker for the petrol **Honda ZR-V 1.5 turbo**, reading the car through a
Bluetooth ELM327 OBD adapter. Arabic/English UI (Arabic by default, one-tap switch in the
top bar), metric units, simplified main screen: values first, advanced tools behind
**«متقدم ▸»**.

**Development version: 2.16.10** (versionCode 21610).
Latest APK: https://github.com/moustafamagdi/fork-zrv-health/releases/latest
(asset `ZR-V-Health.apk`).

Fork of [zakwakian/obd2-reader](https://github.com/zakwakian/obd2-reader) (MIT, see
`LICENSE`). Upstream feature list: `docs/FEATURES.md`. ZR-V-specifics are below.

## What it does

- **Live readings** over ELM327: speed (OBD + GPS side by side, learned correction
  factor), RPM, coolant (PID 67), throttle/load/manifold/timing, MAF (66), intake-air
  sensors (68), boost control (70), wastegate (72), fuel trims, lambda, control-module
  voltage (PID 42 — never raw ATRV, uncalibrated on clone adapters). Verified PIDs:
  `docs/zrv/SUPPORTED_PIDS.md`.
- **Honda-specific readings** probe-verified on a 2025 ZR-V (`docs/zrv/PROBE_NOTES.md`,
  `docs/zrv/HONDA_PIDS_RESEARCH.md`): CVT fluid temperature (confirmed cold-to-warm),
  knock, battery sensor, fuel-pressure candidates.
- **Health**: ready-to-drive card (coolant, CVT temp, RPM stability, charging voltage,
  mixture), fault codes (stored/pending/permanent, freeze frame, readiness, Service 06
  self-tests, multi-module scan with strict reply validation), battery checks.
- **Fuel**: estimated litres/%/range for the 57 L tank (no standard fuel-level PID on
  this car), anchored at each full fill-up, next-fill prediction vs pump litres with
  accuracy tracking, configurable reserve (default 2 of 8 bars; 1 bar matches the car's
  range display) with low-fuel alert.
- **Maintenance center**: manual odometer advanced by trip distance, editable items and
  history, Gulf/hot profile by default (oil 10,000 km or 6 months) vs normal (10,000 km
  or 12 months), oil life calibrated to the car's remaining-km display, CVT-fluid life
  from time above 100/110 °C + km + time.
- **My trips** lists local recordings, replays sensor data and speed-coloured routes, and exports GPX/KML. In the viewer, A marks the first usable GPS fix, B the last. Tap a point to seek. Speed changes over a roughly one-second interval mark possible hard acceleration (above 10 km/h per second) and braking (below −12 km/h per second). Stops require at least three seconds at or below 1 km/h after moving. These are estimates, not incident reports.
- **Privacy and maps**. Saving GPS requires an explicit choice. Replays use local CSV files. Choosing Streets requests the visible tiles from [OpenStreetMap](https://www.openstreetmap.org/copyright), revealing the viewed area and IP. Tiles are cached in app cache, with stale tiles removed on later use. No recording is sent to the map provider. Exports contain location data and remain separate from local recordings.
- **Coverage**. GPS gaps over ten seconds split the track. Sensor gaps over two seconds are excluded from fuel and distance totals. Missing CVT and fuel readings display a dash. Fuel estimates use recorded flow or MAF where available. The estimates in older CSV files may differ from calibrated dashboard values.
- **Android Auto** card grid on the car screen (see below).
- **Self-update** from this repo's GitHub Releases, two install paths: normal, and via
  King Installer to stay visible in Android Auto.

## Continue development in another program

```bash
git clone https://github.com/moustafamagdi/fork-zrv-health.git
cd fork-zrv-health
```

Open in Android Studio (or editor + Gradle CLI). JDK 17, compileSdk 37, minSdk 26,
targetSdk 34, Kotlin, single module `:app`, applicationId
`com.moustafamagdi.zrvhealth`, namespace `com.obdreader.app` (kept from upstream).

```bash
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:testDebugUnitTest    # unit tests
```

Windows uses `gradlew.bat`. The pinned wrapper is included. Version is `obdVersion` in `gradle.properties`; `versionCode` derives from
it (2.16.10 → 21610) in `app/build.gradle.kts`. Bump version + add a top `CHANGELOG.md`
entry for every release.

### Release signing — read first

Every release **must** use the same persistent keystore or phones refuse the update.
Release certificate SHA-256:

```
c9dc3ceb18da5e047615795eb1b78d4caeed585490582646d47e76105f72ee44
```

The keystore/password are **not in this repo and must never be committed** (`.gitignore`
blocks `*.jks`, `*.keystore`, `keystore.properties`): this repo is a public fork and
cannot be made private. The owner stores the keystore in a separate **private
signing-keys repository** (`app-signing-keys`, under `zrv-health/`), and the keystore
password is kept separately by the owner — it is in neither repo and is required to
build a release. A new machine/developer needs both from the owner via a secure
channel, or CI secrets (below). Local release build:

```bash
export OBD_KEYSTORE_FILE=/path/to/zrv-health-release.jks
export OBD_KEYSTORE_PASSWORD=...   # from the owner, never commit
export OBD_KEY_ALIAS=zrv-health
export OBD_KEY_PASSWORD=...
./gradlew :app:assembleRelease
# app/build/outputs/apk/release/app-release.apk -> publish as ZR-V-Health.apk
apksigner verify --print-certs ZR-V-Health.apk   # digest must match above
```

Alternatively a gitignored `keystore.properties` in the repo root (`storeFile`,
`storePassword`, `keyAlias`, `keyPassword`). Without a key, release falls back to the
debug key: fine for testing, **never publish it** — it won't update over a real release.

### Releasing

Historical correction: the 2.16.9 APK identifies as 21609 but its Git tag points to upstream 2.5.36. The original source revision is unverified. Do not rebuild that tag as the fork. Keep historical tags intact.

Tag `v<version>-build<versionCode>` (e.g. `v2.16.9-build21609`), asset
`ZR-V-Health.apk`. The updater reads `releases/latest`, prefers `ZR-V-Health.apk`, then
legacy `OBD2Reader.apk`, then any `.apk`.

1. **GitHub Actions** (`.github/workflows/build.yml`): push to `main` with raised
   `obdVersion` + CHANGELOG entry. `check` verifies version/build is newer than the
   newest release; `release` (environment `release`, manual approval) signs from
   environment secrets `OBD_KEYSTORE_BASE64`, `OBD_KEYSTORE_PASSWORD`, `OBD_KEY_ALIAS`,
   `OBD_KEY_PASSWORD`, verifies the certificate above, publishes a **pre-release** and release-identity.json pinned to the checked-out SHA. The candidate workflow verifies the exact tag, SHA, digest, package, version and signer before each upgrade and clean install.
   `install-test.yml` install-tests it and promotes to latest on success. **Those
   secrets must be set in the repo's `release` environment first** — until then the
   release job stops and publishes nothing. Background: `docs/RELEASING.md` (upstream;
   its build-number/asset details are superseded by this README).
2. **Manual**: build locally with the persistent key, verify certificate, create the
   release with the tag convention, upload `ZR-V-Health.apk`.

## Architecture

Single-module Kotlin app, no DI framework, programmatic views (not Compose) split across
`Main*.kt` in `app/src/main/java/com/obdreader/app/` (one screen/sheet area per file;
`MainSimple.kt` owns the simplified screen + `advanced_ui` state, see
`docs/adr-2.14-simple-ui.md`).

- `obd/` — ELM327 protocol, PID decoders (`Pids.kt`, `ElmParser.kt`), live polling,
  module scan/DTC parsing, ZR-V logic (`ZrvHealth`, `ZrvFuel`, `ZrvMaintenance`,
  `ZrvProbe`, `ReadyToDrive`), update check.
- `session/` — connection state, preferences, telemetry (`Telemetry`, `ZrvTelemetry`),
  GPS speed (speed only; coordinates discarded), updater, language.
- `car/` — Android Auto: `ObdCarAppService`, `DashboardScreen` (card grid),
  `CodesScreen`, `CarDiag` (session/error log on phone + `android_auto` telemetry).
- `ui/`, `widget/` — theming, home-screen widget.
- Strings: `res/values/strings.xml` + `res/values-ar/strings.xml` — keep both complete
  (428/428 at 2.16.9); hardcoded reading labels must localize at display.
- Tests: `app/src/test/java/com/obdreader/app/` (JUnit).

## Telemetry backend (opt-in)

Off by default. The dashboard and probe sheet use the same review dialog. A fresh grant covers vehicle readings, speed, raw diagnostics, app settings and Auto events. A separate unchecked option adds trips and ownership history. Stopping revokes the grant and removes pending events. Previously uploaded data stays on the server. Random ID per grant, no
name/VIN/GPS location or route/free-text notes/secrets/raw logs/demo data; the server
rejects VIN/location/name/email/phone/plate fields.

- Source in `telemetry/` (`worker.js`, `schema.sql`) for redeploy. Live:
  `https://zrv-health-telemetry.moustafa-magdi.workers.dev` (`GET /health`,
  `POST /v1/sessions`, `POST /v1/readings`); dashboard at `/dashboard` behind Cloudflare
  Access (owner only) with a `DASHBOARD_TOKEN` Worker-secret fallback (value not in
  this repo).
- App endpoint: `ZrvTelemetry.BASE` in `session/ZrvTelemetry.kt`.
- Redeploy needs the owner's Cloudflare account (Workers + D1 + Access), D1 bound as
  `DB`, `telemetry/schema.sql` applied.

## Android Auto and King Installer

Android Auto only shows apps installed as if from Google Play. The **«إصلاح Android
Auto»** button sends the app's APK to **King Installer** (`com.example.kinginstaller`)
to reinstall it so it appears in the car. A normal update hides it again, so the update
dialog offers normal and **Android Auto (King Installer)** paths — use the latter if you
use the car screen.

Host limits learned on the real head unit (do not regress): max **2 actions** per
template (header counts), every `GridItem` needs an icon, max 6 cards, fixed titles
with only values changing, updates ≤1/second and only on change. Fallback shows the
exception; session events log on the phone under the Fix Android Auto button.

## Known limitations

- Clone ELM327 adapters truncate long replies (owner's unbranded v2.1: 31 of 43 bytes),
  so ECU odometer and per-cylinder misfire counters are unreadable with it; odometer is
  estimated from trip distance. A genuine large-frame adapter (e.g. Vgate vLinker MC+)
  should fix this.
- Cluster ECU doesn't answer odometer/fuel-litres/ambient/range; no oil-temp/viscosity/
  moisture sensor exists — fuel level, oil life, CVT life are labelled estimates.
- Raw adapter voltage (ATRV) is uncalibrated on clones (17.2 V while running); app
  trusts PID 42 and suppresses implausible alerts.
- Clone multi-PID replies may return only the first frame; app re-requests missing
  readings individually and disables multi-PID for the session.
- GCC TPMS is indirect: no tire-pressure values exist.
- CI releasing needs the `release` environment secrets (above); until set, releases are
  manual. Personal use vs publication undecided; telemetry/dashboard owner-only.

## Next steps

1. Verify 2.16.9 in the car: Auto card layout (3+3), fuel-card readability, diagnostics
   text stability while scrolling.
2. Set `release` environment secrets; run one end-to-end CI release.
3. Test a genuine large-frame adapter; switch maintenance to the real odometer.
4. Confirm next fill-up prediction accuracy and reserve behaviour (1-bar reserve
   matches the car's range display).
5. Decide personal use vs publication.

## License

MIT, inherited from upstream obd2-reader. See `LICENSE`.
