#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-results
capture_pid=""
finish_capture() {
  if [ -n "$capture_pid" ]; then
    kill "$capture_pid" 2>/dev/null || true
    wait "$capture_pid" 2>/dev/null || true
  fi
  adb logcat -d > emulator-results/resource-logcat.txt || true
  grep -F SEYRO_UDP_LIFECYCLE emulator-results/resource-live-logcat.txt > emulator-results/udp-lifecycle.txt || true
  adb shell dumpsys meminfo com.seyro.vpn > emulator-results/resource-meminfo.txt || true
}
trap finish_capture EXIT
adb shell am force-stop com.seyro.vpn
adb logcat -G 16M
adb logcat -v threadtime > emulator-results/resource-live-logcat.txt &
capture_pid=$!
install_apk() {
  local attempt
  for attempt in 1 2 3; do
    if timeout 60 adb wait-for-device &&
       [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] &&
       adb shell pm path android >/dev/null &&
       adb install "$@"; then
      return 0
    fi
    if [ "$attempt" -lt 3 ]; then sleep 5; fi
  done
  return 1
}
install_apk -r seyro.apk
install_apk -r -t upgrade-test.apk
grant_vpn() {
  adb shell appops set --user 0 com.seyro.vpn ACTIVATE_VPN allow
  adb shell appops get --user 0 com.seyro.vpn ACTIVATE_VPN | tee -a emulator-results/vpn-permission.txt
}
grant_vpn
adb shell am start -W -n com.seyro.vpn/.MainActivity
adb shell am instrument -w -e class com.seyro.vpn.UnixSocketCleanupTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/unix-socket-test.txt
grep -F 'OK (3 tests)' emulator-results/unix-socket-test.txt
# Mandatory IPC regression before resource stress.
adb shell am instrument -w -e class com.seyro.vpn.VpnSnapshotBridgeTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/vpn-snapshot-bridge.txt
grep -F 'OK (1 test)' emulator-results/vpn-snapshot-bridge.txt
adb shell am instrument -w -e class com.seyro.vpn.VpnSnapshotClientTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/vpn-snapshot-client.txt
grep -F 'OK (1 test)' emulator-results/vpn-snapshot-client.txt
routing_status=0
adb shell am instrument -w -e class com.seyro.vpn.HotRoutingResourceTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/hot-routing-resource-test.txt || routing_status=1
grep -F 'OK (1 test)' emulator-results/hot-routing-resource-test.txt || routing_status=1
component_status=0
for spec in 'TrafficStatsResourceTest:STATS' 'NativeControllerResourceTest#fiftyDnsCycles:DNS' 'NativeControllerResourceTest#fiftyDialerOwnerCycles:DIALER' 'TunNativeResourceTest:TUN' 'ActiveTrafficResourceTest#fiftyHttps:HTTPS' 'ActiveTrafficResourceTest#fiftyDns:DNS_TRAFFIC' 'ActiveTrafficResourceTest#dnsIdleRegression:DNS_IDLE' 'ActiveTrafficResourceTest#fiftyTcp:TCP_TRAFFIC'; do
  class="${spec%:*}"
  component="${spec#*:}"
  report="emulator-results/component-$component.txt"
  grant_vpn
  adb shell am instrument -w -e class "com.seyro.vpn.$class" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee "$report" || component_status=1
  grep -F 'OK (1 test)' "$report" || component_status=1
  test "$(grep -c "SEYRO_COMPONENT,$component,[0-9]*,stop," "$report" || true)" -eq 50 || component_status=1
  if [ "$component" = DNS_IDLE ]; then
    test "$(grep -c 'SEYRO_COMPONENT,DNS_IDLE,[0-9]*,idle,' "$report" || true)" -eq 33 || component_status=1
    python3 -c 'import re,sys; ids=set(re.findall(r"socket:\\[\\d+\\]",open(sys.argv[1]).read())); print("".join(line for line in open(sys.argv[2]) if "SEYRO_UDP_LIFECYCLE" in line and any("inode="+i+" " in line for i in ids)),end="")' "$report" emulator-results/resource-live-logcat.txt | tee emulator-results/dns-idle-lifecycle.txt
    grep -F SEYRO_UDP_LIFECYCLE emulator-results/resource-live-logcat.txt | tail -n 250 || true
  fi
done
native_status=0
adb shell am instrument -w -e class com.seyro.vpn.NativeResourceTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/native-resource-test.txt || native_status=1
grep -F 'OK (1 test)' emulator-results/native-resource-test.txt || native_status=1
test "$(grep -c 'SEYRO_NATIVE,' emulator-results/native-resource-test.txt)" -eq 50 || native_status=1
grant_vpn
adb shell am instrument -w -e class com.seyro.vpn.VpnResourceStressTest com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee emulator-results/resource-test.txt
grep -F 'OK (1 test)' emulator-results/resource-test.txt
test "$(grep -c 'SEYRO_RESOURCE,' emulator-results/resource-test.txt)" -eq 50

adb logcat -d > emulator-results/resource-logcat.txt
grep -F SEYRO_UDP_LIFECYCLE emulator-results/resource-live-logcat.txt > emulator-results/udp-lifecycle.txt
test -s emulator-results/udp-lifecycle.txt
for event in create freedom_owner read write cancel close; do
  grep -q "event=$event " emulator-results/udp-lifecycle.txt
done

test "$native_status" -eq 0

test "$routing_status" -eq 0

test "$component_status" -eq 0

# Additional mandatory Android wire recovery gate; all previous gates remain intact.
bash ci/test-android-reality.sh
