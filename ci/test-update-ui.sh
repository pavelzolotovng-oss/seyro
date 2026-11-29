#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-results
if ! grep -q '^published baseline ' emulator-results/baseline.txt; then
  echo 'SKIPPED: no older published channel' | tee emulator-results/ui.txt
  exit 0
fi
code="$(awk '/^published baseline / {print $3}' emulator-results/baseline.txt)"
test "$code" -gt 1
adb uninstall com.seyro.vpn.test
adb uninstall com.seyro.vpn
adb install ui-baseline.apk
adb install -t upgrade-test.apk
adb shell appops set com.seyro.vpn REQUEST_INSTALL_PACKAGES allow
adb shell am instrument -w -e class com.seyro.vpn.updates.UpdateUiTest -e expectedCode "$code" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/ui.txt
grep -F 'OK (1 test)' emulator-results/ui.txt
