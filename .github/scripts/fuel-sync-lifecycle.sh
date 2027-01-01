#!/usr/bin/env bash
set -Eeuo pipefail
PKG=com.moustafamagdi.zrvhealth
node .github/scripts/fuel-sync-fixture.mjs &
FIXTURE=$!
trap 'kill "$FIXTURE" || true' EXIT
for i in {1..30}; do curl -fsS http://127.0.0.1:18883/test/status && break; sleep 1; done
curl -fsS http://127.0.0.1:18883/test/status
adb reverse tcp:18883 tcp:18883
# No Internet or actual telematics, including background JobScheduler, on this disposable device.
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
adb install old/app/build/outputs/apk/debug/app-debug.apk
adb shell "run-as $PKG mkdir -p shared_prefs"
adb shell "run-as $PKG sh -c 'cat > shared_prefs/obd_reader.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
  <string name="fuel_upgrade_fixture">baseline-309</string>
  <string name="zrv_fillups">at=1760000000000;l=20.5;odo=41700.0;full=1;price=2.0;est=0.0&#10;at=1760003600000;l=21.1;odo=42000.0;full=1;price=2.0;est=19.0</string>
</map>
XML
adb shell "run-as $PKG sh -c 'cat > shared_prefs/obd_reader_route.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
  <string name="archive302.key">0000000000000000000000000000000000000000000000000000000000000000</string>
  <boolean name="archive302.location" value="true" />
  <boolean name="personal.trip.defaults.v1" value="true" />
</map>
XML
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e class com.obdreader.app.session.FuelSyncLifecycleTest "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee /tmp/fuel-instrumentation.txt
grep -Eq '^OK \(1 test(s)?\)' /tmp/fuel-instrumentation.txt
grep -Eq '^INSTRUMENTATION_CODE: -1$' /tmp/fuel-instrumentation.txt
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|INSTRUMENTATION_STATUS_CODE: -[12]' /tmp/fuel-instrumentation.txt
