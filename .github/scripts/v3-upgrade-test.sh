#!/usr/bin/env bash
set -euo pipefail
PKG=com.moustafamagdi.zrvhealth
# Both are debug builds signed with the same runner's generated debug keystore.
# This checks real Android's update and app-data preservation, not production signer distribution.
adb install old/app/build/outputs/apk/debug/app-debug.apk
adb shell "run-as $PKG mkdir -p shared_prefs"
adb shell "run-as $PKG sh -c 'cat > shared_prefs/obd_reader.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
  <string name="v3_upgrade_fixture">baseline</string>
  <string name="trip_history">start=1000;end=2000;km=25.0;drive=900;conn=1000;idle=60</string>
  <string name="zrv_fillups">at=1000;l=32.3;odo=32473.0;full=1;price=2.33;est=15.0;pred=15.0</string>
</map>
XML
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew --no-daemon connectedDebugAndroidTest
