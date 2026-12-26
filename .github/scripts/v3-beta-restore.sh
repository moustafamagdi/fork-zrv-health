#!/usr/bin/env bash
set -Eeuo pipefail
RESULT=beta-evidence
mkdir -p "$RESULT"
trap 'rc=$?; echo "Beta restore gate failed at line $LINENO (exit $rc)" | tee -a "$RESULT/errors.txt" >&2; exit "$rc"' ERR
exec > >(tee "$RESULT/gate.log") 2>&1
OLD=com.moustafamagdi.zrvhealth
BETA=com.moustafamagdi.zrvhealth.v3beta2
TOOLS=$(dirname "$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)")
APKSIGNER="$TOOLS/apksigner"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
echo 'Creating disposable test-only key; never a production key'
keytool -genkeypair -keystore "$TMP/beta.jks" -storetype JKS -storepass disposable -keypass disposable -alias beta -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=ZR-V V3 Isolated Test'
sign() {
    local input="$1" output="$2"
    echo "Signing $input"
    "$APKSIGNER" sign --ks "$TMP/beta.jks" --ks-key-alias beta --ks-pass pass:disposable --key-pass pass:disposable --out "$output" "$input"
    "$APKSIGNER" verify --print-certs "$output" | tee "$RESULT/$(basename "$output").certificate.txt"
}
sign old/app/build/outputs/apk/debug/app-debug.apk "$TMP/old.apk"
sign old/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk "$TMP/old-test.apk"
sign app/build/outputs/apk/v3beta/app-v3beta.apk "$TMP/beta.apk"
sign app/build/outputs/apk/androidTest/v3beta/app-v3beta-androidTest.apk "$TMP/beta-test.apk"
cert() { sed -En 's/^([Vv][0-9.]+ )?Signer( #[0-9]+|:)? certificate SHA-256 digest:[[:space:]]*([[:xdigit:]]{64})[[:space:]]*$/\3/p' "$RESULT/$1.certificate.txt" | sort -u; }
C=$(cert beta.apk)
[[ "$C" =~ ^[[:xdigit:]]{64}$ && "$C" == "$(cert beta-test.apk)" && "$C" == "$(cert old.apk)" && "$C" == "$(cert old-test.apk)" ]]
echo "Verified matching test-only signer: $C"
"$TOOLS/aapt" dump badging "$TMP/beta.apk" | tee "$RESULT/beta-badging.txt"
grep -F "package: name='$BETA'" "$RESULT/beta-badging.txt"
grep -F 'ZR-V Health V3 Beta 2' "$RESULT/beta-badging.txt"
! grep -E 'android.permission.(REQUEST_INSTALL_PACKAGES|UPDATE_PACKAGES_WITHOUT_USER_ACTION|RECEIVE_BOOT_COMPLETED)' "$RESULT/beta-badging.txt"
install() {
    adb install "$@" | tee "$RESULT/$(basename "${@: -1}").install.txt"
    grep -Fxq Success "$RESULT/$(basename "${@: -1}").install.txt"
}
instrument() {
    local pkg="$1" method="$2" log="$3"
    adb shell am instrument -w -r -e class "$method" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$RESULT/$log"
    grep -Eq '^OK \(1 test(s)?\)' "$RESULT/$log"
    grep -Eq '^INSTRUMENTATION_CODE: -1$' "$RESULT/$log"
    ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|INSTRUMENTATION_STATUS_CODE: -[12]' "$RESULT/$log"
}
echo 'Install pinned baseline and generate an actual old-app backup'
install "$TMP/old.apk"
install -t "$TMP/old-test.apk"
instrument "$OLD" 'com.obdreader.app.session.V3LegacyExportTest#createOldAppBackup' legacy-export.txt
adb exec-out run-as "$OLD" cat files/v3-legacy.zip > "$TMP/legacy.zip"
unzip -t "$TMP/legacy.zip"
unzip -Z1 "$TMP/legacy.zip" | tee "$RESULT/legacy-zip-members.txt"
! grep -Ei 'sqlite|no_backup' "$RESULT/legacy-zip-members.txt"
OLD_HASH=$(sha256sum "$TMP/legacy.zip" | cut -d' ' -f1)
echo "Legacy export SHA-256: $OLD_HASH"
echo 'Install independent beta, transfer the synthetic ZIP only'
install "$TMP/beta.apk"
install -t "$TMP/beta-test.apk"
adb shell pm path "$OLD" | tee "$RESULT/old-package.txt"
adb shell pm path "$BETA" | tee "$RESULT/beta-package.txt"
grep -q '^package:' "$RESULT/old-package.txt"
grep -q '^package:' "$RESULT/beta-package.txt"
adb shell "run-as $BETA mkdir -p files"
adb shell "run-as $BETA sh -c 'cat > files/v3-legacy.zip'" < "$TMP/legacy.zip"
instrument "$BETA" 'com.obdreader.app.session.V3BackupRestoreTest#importOldBackupAndRepeat' restore-repeat.txt
adb shell am force-stop "$BETA"
instrument "$BETA" 'com.obdreader.app.session.V3BackupRestoreTest#verifyAfterRelaunch' restored-relaunch.txt
adb exec-out run-as "$OLD" cat files/v3-legacy.zip > "$TMP/legacy-after.zip"
[[ "$(sha256sum "$TMP/legacy-after.zip" | cut -d' ' -f1)" == "$OLD_HASH" ]]
echo 'Baseline sandbox export unchanged; beta restored independently and survived process relaunch.'
mkdir -p beta-delivery
cp "$TMP/beta.apk" beta-delivery/ZR-V-Health-V3-Beta2.apk
sha256sum beta-delivery/ZR-V-Health-V3-Beta2.apk | tee "$RESULT/beta-apk-sha256.txt"
