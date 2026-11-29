#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-results
trap 'adb logcat -d > emulator-results/ui-logcat.txt || true; adb exec-out screencap -p > emulator-results/ui-final.png || true' EXIT
if ! grep -q '^published baseline ' emulator-results/baseline.txt; then
  echo 'SKIPPED: no older published channel' | tee emulator-results/ui.txt
  exit 0
fi
code="$(awk '/^published baseline / {print $3}' emulator-results/baseline.txt)"
if [ "$code" -le 1 ]; then
  echo "SKIPPED: channel version has no valid lower version" | tee emulator-results/ui.txt
  exit 0
fi
adb uninstall com.seyro.vpn.test
adb uninstall com.seyro.vpn
adb install ui-baseline.apk
installed="$(adb shell dumpsys package com.seyro.vpn | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | sed -n '1p' | tr -d '\r')"
echo "UI baseline installed=$installed expected=$((code - 1))"
test "$installed" = "$((code - 1))"
adb install -t upgrade-test.apk
adb shell am instrument -w -e class com.seyro.vpn.updates.UpgradeTest#seed com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/ui-seed.txt
grep -F 'OK (1 test)' emulator-results/ui-seed.txt
adb shell appops set com.seyro.vpn REQUEST_INSTALL_PACKAGES allow
adb shell am instrument -w -e class com.seyro.vpn.updates.UpdateUiTest -e expectedCode "$code" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/ui.txt
grep -F 'OK (1 test)' emulator-results/ui.txt

# The target process is killed by package replacement, so confirm outside its instrumentation.
python3 ci/confirm-installer.py "$code" | tee emulator-results/ui-confirm.txt
for attempt in $(seq 1 60); do
  installed="$(adb shell dumpsys package com.seyro.vpn | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | sed -n '1p' | tr -d '\r')"
  if [ "$installed" = "$code" ]; then break; fi
  sleep 2
done
test "$installed" = "$code"
adb shell am force-stop com.seyro.vpn
adb shell am start -W -n com.seyro.vpn/.MainActivity | tee emulator-results/relaunch.txt
grep -F 'Status: ok' emulator-results/relaunch.txt
adb shell pidof com.seyro.vpn
adb shell am instrument -w -e class com.seyro.vpn.updates.UpgradeTest#verifyUpgrade -e expectedCode "$code" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/ui-persistence.txt
grep -F 'OK (1 test)' emulator-results/ui-persistence.txt
