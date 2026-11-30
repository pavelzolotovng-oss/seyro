#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-results
trap 'adb logcat -d > emulator-results/logcat.txt || true' EXIT
adb push tun-ownership.test /data/local/tmp/seyro-tun-ownership.test
adb shell chmod 700 /data/local/tmp/seyro-tun-ownership.test
adb shell /data/local/tmp/seyro-tun-ownership.test -test.run TestBorrowedTunOwnership -test.v | tee emulator-results/tun-ownership.txt
grep -F -- '--- PASS: TestBorrowedTunOwnership' emulator-results/tun-ownership.txt
adb shell rm /data/local/tmp/seyro-tun-ownership.test
runner=com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner
test_class=com.seyro.vpn.updates.UpgradeTest
# Isolate test fixtures from any preinstalled candidate on the CI emulator.
for package in com.seyro.vpn.test com.seyro.vpn; do
  if adb shell pm path "$package" | grep -q '^package:'; then
    adb uninstall "$package"
  fi
done
adb install baseline.apk
adb install -t upgrade-test.apk
adb shell am instrument -w -e class "$test_class#seed" "$runner" | tee emulator-results/seed.txt
grep -F 'OK (1 test)' emulator-results/seed.txt
adb install -r seyro.apk | tee emulator-results/install.txt
grep -Fx Success emulator-results/install.txt
adb shell am instrument -w -e class "$test_class#verifyUpgrade" -e requireEncrypted true -e expectedCode "$SEYRO_VERSION_CODE" "$runner" | tee emulator-results/upgrade.txt
grep -F 'OK (1 test)' emulator-results/upgrade.txt
adb shell am instrument -w -e class com.seyro.vpn.GeoRoutingTest "$runner" | tee emulator-results/geo-routing.txt
grep -F 'OK (2 tests)' emulator-results/geo-routing.txt
adb shell am instrument -w -e class com.seyro.vpn.SubscriptionClientTest "$runner" | tee emulator-results/subscription.txt
grep -F 'OK (6 tests)' emulator-results/subscription.txt
adb shell am instrument -w -e class com.seyro.vpn.HwidTest "$runner" | tee emulator-results/hwid.txt
grep -F 'OK (3 tests)' emulator-results/hwid.txt
adb shell am instrument -w -e class com.seyro.vpn.CoreSubscriptionTest "$runner" | tee emulator-results/core-subscription.txt
grep -F 'OK (3 tests)' emulator-results/core-subscription.txt
adb shell am instrument -w -e class com.seyro.vpn.TunnelProbeTest "$runner" | tee emulator-results/tunnel-probe.txt
grep -F 'OK (4 tests)' emulator-results/tunnel-probe.txt
adb shell am instrument -w -e class com.seyro.vpn.RecoveryPolicyTest "$runner" | tee emulator-results/recovery-policy.txt
grep -F 'OK (4 tests)' emulator-results/recovery-policy.txt
adb shell am instrument -w -e class com.seyro.vpn.LocalGrpcTest "$runner" | tee emulator-results/local-grpc.txt
grep -F 'OK (1 test)' emulator-results/local-grpc.txt
if adb install -r baseline.apk > emulator-results/downgrade.txt 2>&1; then
  echo "Unexpected downgrade success"
  exit 1
fi
grep -F INSTALL_FAILED_VERSION_DOWNGRADE emulator-results/downgrade.txt
 -test.v | tee emulator-results/tun-ownership.txt
grep -F -- '--- PASS: TestBorrowedTunOwnership' emulator-results/tun-ownership.txt
adb shell rm /data/local/tmp/seyro-tun-ownership.test
runner=com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner
test_class=com.seyro.vpn.updates.UpgradeTest
# Isolate test fixtures from any preinstalled candidate on the CI emulator.
for package in com.seyro.vpn.test com.seyro.vpn; do
  if adb shell pm path "$package" | grep -q '^package:'; then
    adb uninstall "$package"
  fi
done
adb install baseline.apk
adb install -t upgrade-test.apk
adb shell am instrument -w -e class "$test_class#seed" "$runner" | tee emulator-results/seed.txt
grep -F 'OK (1 test)' emulator-results/seed.txt
adb install -r seyro.apk | tee emulator-results/install.txt
grep -Fx Success emulator-results/install.txt
adb shell am instrument -w -e class "$test_class#verifyUpgrade" -e requireEncrypted true -e expectedCode "$SEYRO_VERSION_CODE" "$runner" | tee emulator-results/upgrade.txt
grep -F 'OK (1 test)' emulator-results/upgrade.txt
adb shell am instrument -w -e class com.seyro.vpn.GeoRoutingTest "$runner" | tee emulator-results/geo-routing.txt
grep -F 'OK (2 tests)' emulator-results/geo-routing.txt
adb shell am instrument -w -e class com.seyro.vpn.SubscriptionClientTest "$runner" | tee emulator-results/subscription.txt
grep -F 'OK (6 tests)' emulator-results/subscription.txt
adb shell am instrument -w -e class com.seyro.vpn.HwidTest "$runner" | tee emulator-results/hwid.txt
grep -F 'OK (3 tests)' emulator-results/hwid.txt
adb shell am instrument -w -e class com.seyro.vpn.CoreSubscriptionTest "$runner" | tee emulator-results/core-subscription.txt
grep -F 'OK (3 tests)' emulator-results/core-subscription.txt
adb shell am instrument -w -e class com.seyro.vpn.TunnelProbeTest "$runner" | tee emulator-results/tunnel-probe.txt
grep -F 'OK (4 tests)' emulator-results/tunnel-probe.txt
adb shell am instrument -w -e class com.seyro.vpn.RecoveryPolicyTest "$runner" | tee emulator-results/recovery-policy.txt
grep -F 'OK (4 tests)' emulator-results/recovery-policy.txt
adb shell am instrument -w -e class com.seyro.vpn.LocalGrpcTest "$runner" | tee emulator-results/local-grpc.txt
grep -F 'OK (1 test)' emulator-results/local-grpc.txt
if adb install -r baseline.apk > emulator-results/downgrade.txt 2>&1; then
  echo "Unexpected downgrade success"
  exit 1
fi
grep -F INSTALL_FAILED_VERSION_DOWNGRADE emulator-results/downgrade.txt
