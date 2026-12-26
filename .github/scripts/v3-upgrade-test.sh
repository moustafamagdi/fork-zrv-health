#!/usr/bin/env bash
set -euo pipefail
PKG=com.moustafamagdi.zrvhealth
OLD=old/app/build/outputs/apk/debug/app-debug.apk
NEW=app/build/outputs/apk/debug/app-debug.apk
TEST=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
RESULT=app/build/outputs/androidTest-results
mkdir -p "$RESULT"
APKSIGNER=$(find "$ANDROID_HOME/build-tools" -name apksigner | sort -V | tail -1)
[[ -x "$APKSIGNER" ]]
# Check the exact prebuilt APKs, not another Gradle packaging invocation in the emulator.
# AGP connectedDebugAndroidTest can report BUILD SUCCESSFUL after an APK install error.
cert() { "$APKSIGNER" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
OLD_CERT=$(cert "$OLD")
NEW_CERT=$(cert "$NEW")
TEST_CERT=$(cert "$TEST")
[[ -n "$OLD_CERT" && "$OLD_CERT" == "$NEW_CERT" && "$NEW_CERT" == "$TEST_CERT" ]]
printf 'Verified matching disposable debug signer: %s\n' "$NEW_CERT" | tee "$RESULT/signer.txt"
sha256sum "$OLD" "$NEW" "$TEST" > "$RESULT/apk-digests.txt"
# Fresh CI emulator only. Never uninstall or overwrite anything on the user's physical phone.
adb install "$OLD" | tee "$RESULT/install-old.txt"
grep -Fxq Success "$RESULT/install-old.txt"
adb shell "run-as $PKG mkdir -p shared_prefs"
adb shell "run-as $PKG sh -c 'cat > shared_prefs/obd_reader.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
  <string name="v3_upgrade_fixture">baseline</string>
  <string name="trip_history">start=1000;end=2000;km=25.0;drive=900;conn=1000;idle=60</string>
  <string name="zrv_fillups">at=1000;l=32.3;odo=32473.0;full=1;price=2.33;est=15.0;pred=15.0</string>
</map>
XML
adb install -r "$NEW" | tee "$RESULT/install-new.txt"
grep -Fxq Success "$RESULT/install-new.txt"
adb shell "run-as $PKG sh -c 'test -f shared_prefs/obd_reader.xml'"
adb install -t "$TEST" | tee "$RESULT/install-test.txt"
grep -Fxq Success "$RESULT/install-test.txt"
# ADB itself can exit zero for failed instrumentation; require the actual successful test and
# completion result, not a green Gradle task or an empty report.
adb shell am instrument -w -r -e class com.obdreader.app.session.V3UpgradeTest \
  "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$RESULT/instrumentation.txt"
grep -Eq '^OK \(1 test(s)?\)' "$RESULT/instrumentation.txt"
grep -Eq '^INSTRUMENTATION_CODE: -1$' "$RESULT/instrumentation.txt"
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|INSTRUMENTATION_STATUS_CODE: -[12]' "$RESULT/instrumentation.txt"
