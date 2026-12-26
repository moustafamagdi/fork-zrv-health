#!/usr/bin/env bash
set -Eeuo pipefail
PKG=com.moustafamagdi.zrvhealth
OLD_IN=old/app/build/outputs/apk/debug/app-debug.apk
NEW_IN=app/build/outputs/apk/debug/app-debug.apk
TEST_IN=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
RESULT=app/build/outputs/androidTest-results
mkdir -p "$RESULT"
trap 'rc=$?; echo "Upgrade gate failed at line $LINENO (exit $rc)" | tee -a "$RESULT/gate-errors.txt" >&2; exit "$rc"' ERR
exec > >(tee "$RESULT/upgrade-gate.log") 2>&1
echo 'Step: inspect prebuilt APK paths and choose Android apksigner'
APKSIGNER=$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)
echo "apksigner=$APKSIGNER"
[[ -x "$APKSIGNER" ]]
ls -l "$OLD_IN" "$NEW_IN" "$TEST_IN"
sha256sum "$OLD_IN" "$NEW_IN" "$TEST_IN" | tee "$RESULT/original-apk-digests.txt"
# Sign throwaway copies, never modify build outputs nor use a production or personal key.
# This makes the previous, candidate and instrumentation APK certificate identical by design.
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
KEY="$TMP/upgrade-only.jks"
echo 'Step: generate one ephemeral instrumentation-only signer'
keytool -genkeypair -keystore "$KEY" -storetype JKS -storepass disposable -keypass disposable -alias upgrade -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=Disposable CI Upgrade Test'
OLD="$TMP/old.apk"
NEW="$TMP/new.apk"
TEST="$TMP/test.apk"
for input_output in "$OLD_IN|$OLD" "$NEW_IN|$NEW" "$TEST_IN|$TEST"; do
  input=${input_output%%|*}
  output=${input_output#*|}
  echo "Step: re-sign and verify $input"
  "$APKSIGNER" sign --ks "$KEY" --ks-key-alias upgrade --ks-pass pass:disposable --key-pass pass:disposable --out "$output" "$input"
  "$APKSIGNER" verify --print-certs "$output" | tee "$RESULT/$(basename "$output").certificate.txt"
done
cert() { sed -En 's/^([Vv][0-9.]+ )?Signer( #[0-9]+|:)? certificate SHA-256 digest:[[:space:]]*([[:xdigit:]]{64})[[:space:]]*$/\3/p' "$RESULT/$(basename "$1").certificate.txt" | sort -u; }
OLD_CERT=$(cert "$OLD")
NEW_CERT=$(cert "$NEW")
TEST_CERT=$(cert "$TEST")
echo "Signer digests: baseline=$OLD_CERT V3=$NEW_CERT instrumentation=$TEST_CERT"
[[ "$OLD_CERT" =~ ^[[:xdigit:]]{64}$ && "$OLD_CERT" == "$NEW_CERT" && "$NEW_CERT" == "$TEST_CERT" ]]
printf 'Verified matching disposable debug signer: %s\n' "$NEW_CERT" | tee "$RESULT/signer.txt"
sha256sum "$OLD" "$NEW" "$TEST" | tee "$RESULT/apk-digests.txt"
echo 'Step: install baseline, seed private sandbox history, upgrade and execute instrumentation'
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
  <string name="zrv_maint_items">id=OIL;km=12345;mo=7;at=500;odo=32000.0</string>
  <string name="zrv_maint_history">id=OIL;at=500;odo=32000.0;cost=90.0;note=baseline</string>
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
