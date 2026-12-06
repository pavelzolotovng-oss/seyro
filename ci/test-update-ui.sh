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
test -s ui-baseline.apk
adb install ui-baseline.apk
installed="$(adb shell dumpsys package com.seyro.vpn | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | sed -n '1p' | tr -d '\r')"
echo "UI baseline installed=$installed expected=$code"
test "$installed" = "$code"
code="$SEYRO_VERSION_CODE"
adb install -t upgrade-test.apk
adb shell am instrument -w -e class com.seyro.vpn.updates.UpgradeTest#seed com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/ui-seed.txt
grep -F 'OK (1 test)' emulator-results/ui-seed.txt
adb shell appops set com.seyro.vpn REQUEST_INSTALL_PACKAGES allow
adb logcat -c
adb shell am instrument -w -e class com.seyro.vpn.updates.UpdateUiTest -e expectedCode "$code" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner > emulator-results/ui.txt 2>&1 &
ui_pid=$!
# Wait for the test to verify the downloaded APK and open the real installer.
# Do not let instrumentation exit before the host confirms the dialog.
for attempt in $(seq 1 600); do
  if adb logcat -d -s System.out:I | grep -F 'SEYRO_INSTALLER_READY' > /dev/null; then break; fi
  if ! kill -0 "$ui_pid" 2>/dev/null; then cat emulator-results/ui.txt; exit 1; fi
  sleep 2
done
adb logcat -d -s System.out:I | grep -F 'SEYRO_INSTALLER_READY'
python3 ci/confirm-installer.py "$code" | tee emulator-results/ui-confirm.txt
for attempt in $(seq 1 60); do
  installed="$(adb shell dumpsys package com.seyro.vpn | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | sed -n '1p' | tr -d '\r')"
  if [ "$installed" = "$code" ]; then break; fi
  sleep 2
done
if [ "$installed" != "$code" ]; then
  echo "ERROR: installer did not install expected version $code (actual $installed)"
  cat emulator-results/ui.txt
  adb shell dumpsys window > emulator-results/install-window.txt
  adb shell dumpsys package com.seyro.vpn > emulator-results/install-package.txt
  adb logcat -d -s PackageInstaller PackageInstallerSession PackageManager > emulator-results/install-system.txt
  cat emulator-results/install-system.txt
  exit 1
fi
wait "$ui_pid" || true
# The version can become visible before PackageInstaller finishes its UI transition.
# Dismiss the completed installer and wait for its activity to lose focus.
adb shell input keyevent KEYCODE_HOME
installer_gone=0
for attempt in $(seq 1 30); do
  focus="$(adb shell dumpsys window | grep -m1 mCurrentFocus || true)"
  if [[ -n "$focus" && "$focus" != *packageinstaller* && "$focus" != *permissioncontroller* && "$focus" != *null* ]]; then
    installer_gone=1
    break
  fi
  sleep 1
done
test "$installer_gone" = 1
# Package replacement broadcasts can still force-stop the app after the
# version becomes visible. Drain the system broadcast queue before relaunch.
# Version visibility does not imply the package replacement transaction is finished.
# API 35 exposes frozen packages in dumpsys package.
unfrozen=0
for attempt in $(seq 1 60); do
  adb shell dumpsys package frozen > emulator-results/relaunch-frozen.txt
  if grep -qi 'frozen packages' emulator-results/relaunch-frozen.txt && ! grep -Fq 'com.seyro.vpn' emulator-results/relaunch-frozen.txt; then
    unfrozen=1
    break
  fi
  sleep 1
done
test "$unfrozen" = 1
adb shell am wait-for-broadcast-idle | tee emulator-results/relaunch-broadcast-idle.txt
adb shell am force-stop com.seyro.vpn
adb shell am start -W -n com.seyro.vpn/.MainActivity | tee emulator-results/relaunch.txt
grep -F 'Status: ok' emulator-results/relaunch.txt
# Wait for a stable main process, not just ActivityManager's launch acknowledgement.
pid=""
stable=0
for attempt in $(seq 1 30); do
  current="$(adb shell pidof com.seyro.vpn | tr -d '\r' || true)"
  if [[ "$current" =~ ^[0-9]+$ ]]; then
    if [ "$current" = "$pid" ]; then stable=$((stable + 1)); else stable=1; fi
    pid="$current"
    if [ "$stable" -ge 3 ]; then break; fi
  else
    pid=""
    stable=0
  fi
  sleep 1
done
if [ "$stable" -lt 3 ]; then
  echo "ERROR: SEYRO main process did not remain alive after relaunch"
  adb logcat -d -b crash | tee emulator-results/relaunch-crash.txt
  adb shell dumpsys activity activities > emulator-results/relaunch-activities.txt
  exit 1
fi
echo "Stable SEYRO process: $pid" | tee -a emulator-results/relaunch.txt
adb shell am instrument -w -e class com.seyro.vpn.updates.UpgradeTest#verifyUpgrade -e expectedCode "$code" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/ui-persistence.txt
grep -F 'OK (1 test)' emulator-results/ui-persistence.txt

adb shell am instrument -w -e class com.seyro.vpn.PowerButtonLayoutTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/power-label-layout.txt
grep -F 'OK (1 test)' emulator-results/power-label-layout.txt
