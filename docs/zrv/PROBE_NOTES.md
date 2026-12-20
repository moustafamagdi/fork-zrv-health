# ZR-V Health — Honda enhanced-PID probe notes

Status on 2026-12-18: **implemented, unit-tested, debug APK built, lint passed.
Not pushed.** Local branch `zrv-health-probe`, commit `b59df95` on top of v2
`6d6a475`. Parent pushes to `moustafamagdi/fork-zrv-health`; `main` untouched.
User approved: "اعمل نسخة تجريبية فيها وضع فحص Honda PIDs".
Definitions from `HONDA_PIDS_RESEARCH.md` (OBDb Honda-ZR-V signal set, CC BY-SA 4.0;
credit line in the probe screen footer and in the shared log).

## What it does

A card **فحص Honda PIDs (تجريبي)** on Diagnostics opens an Arabic sheet: instructions
(parked, handbrake, engine idling warm or ignition on), a context snapshot
(RPM, coolant, speed, PID-42 voltage, adapter/protocol summary), a run/stop button,
one row per probe (name, status, decoded candidate value, expected range, selectable
raw hex), share + copy of the full log, and persistence of the last run's log in
SharedPreferences (`zrv_probe_log`/`zrv_probe_at`). Starting is refused while the
live speed reading is above 0.5 km/h.

Probes, in order (all read-only service 22, plus standard service 06):
odometer ECM `18DA10F1 222660`, odometer cluster `18DA60F1 227022`,
fuel level litres `18DA60F1 227029`, CVT fluid temperature `18DA1EF1 222301`
(shows **both** byte candidates — OBDb response byte 26 and the conflicting
data-byte-26 position — plus the sensor-voltage byte and input-shaft rpm, so the
raw reply settles the offset), misfire counters `222663`, knock control `222662`,
outside temperature `227028`, estimated range `22702A`, A/C clutch `222610`,
brake pressure `18DA28F1 224005`, battery-sensor block `222681` (voltage candidate,
placement unconfirmed), DI fuel pressure `22268E` (two candidates), Mode 06
misfire monitors `06A2`–`06A5` on the functional address, and two confirm-absent
probes expected to refuse: oil temperature `222666`, maintenance minder `227060`.
Outside temp / range / A/C clutch / brake pressure have no decoded layout in the
research, so they are captured raw-only and labelled as such.

## Adapter handling / safety

- Reuses the existing connection and `ElmClient` mutex. Live polling pauses for the
  whole run (`hondaProbeActive` flag checked at each poll cycle); each probe is one
  atomic `ElmClient.sequence`, so nothing can interleave mid-probe.
- Per module probe, exact AT sequence: `ATCP 18`, `ATSH DAxxF1`, `ATCRA 18DAF1xx`,
  `ATFCSH 18DAxxF1`, `ATFCSD 300000`, `ATFCSM 1`, then the request (6 s timeout;
  setup commands 1.5 s). On an 11-bit car it first switches protocol (`ATSP7`)
  and switches back after; the ZR-V already talks 29-bit so normally no switch.
- Restore always runs in the sequence's finally (NonCancellable, so cancel too):
  `ATFCSM 0`, `ATCRA` (clear filter), `ATSH 18DB33F1` (functional header for the
  car's protocol), plus protocol switch-back if one happened. The adapter is never
  left pointed at a module.
- Headers stay off (ATH0, the app's normal config); ISO-TP multi-frame replies are
  reassembled by the existing `ElmParser` framed-line handling. Raw reply lines are
  kept verbatim per probe.
- Classification per attempt: OK / NO DATA / negative response with NRC + Arabic
  meaning / timeout / BUFFER FULL / adapter refused (`?`) / malformed. One retry
  (2 attempts total) only on timeout or NO DATA. A security-related NRC
  (33/35/36/37) aborts the remaining probes (marked اتخطّت). No writes, no security
  access, no session control, no code clearing — every request also passes the
  app's existing `ReadOnlyGuard` (22/06 are read services; unit-tested).
- Cancel button cancels the run job; the in-flight sequence still restores the
  adapter. Note a blocking socket read may take until its timeout to notice cancel.

## Files changed (commit b59df95, 9 files)

New: `obd/ZrvProbe.kt` (probe definitions, decoders, classification, AT sequence
builders, log text), `MainZrvProbe.kt` (Arabic sheet UI),
`test/.../ZrvProbeTest.kt` (10 tests).
Modified: `session/ObdSession.kt` (`runHondaProbe` + polling pause flag),
`session/AppPrefs.kt` (probe log keys), `MainActivity.kt` (setup hook),
`layout/activity_main.xml` (probe card), `gradle.properties` (2.7.1-probe),
`CHANGELOG.md`. No workflow files touched. MIT/upstream attribution preserved.

Note: versionName `2.7.1-probe` compares as 2.7.0 in the app's changelog version
compare (non-numeric part reads as 0), so the in-app "what's new" won't flag it —
fine for a test build handed over directly.

## Build/test evidence (local, 2026-12-18)

Same toolchain as v1/v2 (`~/workspace/toolchain`, `run_gradle.sh`, local Maven).

- `:app:compileDebugUnitTestKotlin :app:assembleDebug`: **BUILD SUCCESSFUL**.
- Unit tests via JUnitCore (Gradle executor socket blocked, as before):
  **587 tests, OK** (577 from v2 + 10 new: odometer/fuel/CVT-candidates/misfire/
  knock decoding from research offsets, NRC/NO DATA/BUFFER FULL/timeout/malformed
  classification, security-refusal abort flag, retry policy, header command
  sequence, read-only guard on every probe request, log credit line).
  Classpath note: JUnit 4.13.2 + hamcrest + kotlin-stdlib + coroutines core/test
  1.9.0 from local Maven first, `app/src/main/resources`, main+test classes,
  debug R.jar, non-instrumented transform jars, android.jar last.
- `:app:lintRelease`: **BUILD SUCCESSFUL**.
- APK: `~/workspace/zrv-health-tracker/ZRV-Health-2.7.1-probe-debug.apk`
  (11,945,580 bytes, sha256
  `59e7d9858ab6d1202c89783b2655a41a9b3121f97e25d03abbd99bb63f52bc51`,
  versionName 2.7.1-probe, debug-signed, installs over v2).

## Known adapter risks

- The generic "ELM327 v2.1" clone may fake its version: `OK` to ATCP/ATSH/ATCRA/
  ATFC* does not prove 29-bit header + flow-control delivery, and long multi-frame
  replies (odometer, fuel, misfire blocks) may hit BUFFER FULL or truncate.
- If every module probe fails but Mode 06 answers, that's the adapter's addressing
  limit, not the car — the fix is a known-good adapter (OBDLink/STN class), no
  app-side workaround.
- Decoded values are candidates until dash-checked; CVT temperature especially
  (offset conflict documented in research). Nothing here feeds the health/fuel/
  maintenance features yet.

## Exact user test script

1. Install the APK over v2. Park, handbrake on, engine idling warm (coolant
   ~85–95 °C if possible), adapter connected, live data updating.
2. Diagnostics → **فحص Honda PIDs (تجريبي)** → **فتح وضع الفحص**. Check the context
   line shows idle RPM, coolant, speed 0.
3. Note the dash odometer (km), fuel gauge fraction, outside temperature and
   estimated range. Tap **بدء الفحص**; don't drive. It takes a minute or two;
   live readings pause and return by themselves.
4. When it finishes: compare odometer rows vs dash km, fuel litres vs gauge
   (≤57 L), CVT candidates (cold ≈ ambient; warm idle rising slowly, below
   coolant), misfires (expect 0). Screenshot the sheet (scroll for all rows).
5. Tap **مشاركة سجل الفحص** and send the log file. Repeat the fuel row after a
   fill-up if convenient (just re-run the probe).
6. If any warning light appears or anything feels wrong: tap إيقاف, screenshot,
   send the log anyway.

What outcomes mean:
- **Odometer OK and equals dash** → header + flow control + multi-frame all work
  on this clone; every other row's result is then about the car/module, and
  odometer/fuel can replace manual entry/estimation in the next version.
- **All module probes NO DATA/timeout, Mode 06 OK** → adapter can't do addressed
  29-bit reads; try a known-good adapter before concluding anything about the car.
- **BUFFER FULL on the long blocks only** → clone reassembly limit; short replies
  (knock, CVT) may still be usable; a better adapter unlocks the rest.
- **Odometer/fuel OK but CVT refused/silent** → TCM enhanced data differs on this
  car (untested in research); CVT temperature stays unavailable, no harm.
- **7F 22 31 on oil temp / maintenance** → confirms research: unsupported on the
  petrol ZR-V; keep the v2 oil-life estimate. A security NRC anywhere aborts the
  run by design — send the log, do not retry with other tools.

## Update 2026-12-18 20:55 in-car run — multi-frame truncation found, pacing fix in 2.8.1-telemetry

First real run (2.8.0-telemetry, coolant 51 °C, RPM 993, ELM327 v2.1 clone,
ISO 15765-4 CAN 29-bit): ECM/TCM enhanced probes **do answer** addressed reads.
But every long reply (222660 odometer, 222663 misfire, 222662 knock, 222610,
222681, 22268E, 222301 CVT) arrived as exactly frames 0-4 = 34 bytes incl. the
62xxxx header = **31 data bytes**, with the old flow control `ATFCSD 300000`
(BS=0 unlimited, STmin=0). Research puts odometer km at data bytes 40-42 and
misfire counts at data bytes 31-38, so both decoded as "shorter than expected";
the clone is dropping the ISO-TP tail. Cluster (0x60) and VSA (0x28) probes
were all NO DATA; oil temp / maintenance minder NO DATA as research predicted.
CVT: byte-26 candidate gave 33 °C (plausible vs coolant 51 °C), OBDb byte-23
candidate gave -40 °C (rejected) — dual-candidate display kept.

Fix in **2.8.1-telemetry** (branch `zrv-health-telemetry`): probe flow control
paced to `ATFCSD 30010A` (BS=1 frame/block, STmin=10 ms) in `ZrvProbe` only
(ModuleScan/ObdSession paths untouched); each probe now declares
`minDataBytes` and a reply shorter than that is labelled **الرد اتقطع (ناقص)**
with received/needed byte counts in the row and shared log. Unit tests use the
verbatim 222660/222663 frames from this run as fixtures. 594 tests OK,
lintRelease run at build time (see commit/report). Retest: cold first start
and hot after a drive; success = odometer row shows dash km and misfire counts
decode (expect 0), CVT candidate tracks warm-up below coolant.
