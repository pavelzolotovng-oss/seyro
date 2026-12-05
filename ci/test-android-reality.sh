#!/usr/bin/env bash
set -euo pipefail
python3 ci/test-udp-fixture.py
dir="$PWD/emulator-results/android-reality"
mkdir -p "$dir"
manifest="$dir/manifest.json"
report="$dir/instrumentation.txt"
rm -f "$manifest" "$dir/manifest.command" "$dir/manifest.ack" "$dir/"*.access
python3 -u ci/android-reality-fixture.py ./xray-fixture "$manifest" > "$dir/fixture.log" 2>&1 &
fixture=$!
test_pid=
cleanup() {
  if [ -n "$test_pid" ]; then kill "$test_pid" 2>/dev/null || true; fi
  adb shell dumpsys connectivity > "$dir/network-final.txt" || true
  adb shell dumpsys wifi > "$dir/wifi-final.txt" || true
  adb shell dumpsys telephony.registry > "$dir/telephony-final.txt" || true
  adb shell svc wifi enable || true
  adb shell svc data enable || true
  kill "$fixture" 2>/dev/null || true
  wait "$fixture" 2>/dev/null || true
  rm -f "$manifest" "$dir/manifest.command" "$dir/manifest.ack"
}
trap cleanup EXIT
for i in $(seq 1 100); do
  test -s "$manifest" && break
  kill -0 "$fixture"
  sleep .2
done
test -s "$manifest"
tcp=$(python3 -c 'import json,base64,sys; print(base64.b64encode(json.dumps(json.load(open(sys.argv[1]))["tcp"]).encode()).decode())' "$manifest")
xhttp=$(python3 -c 'import json,base64,sys; print(base64.b64encode(json.dumps(json.load(open(sys.argv[1]))["xhttp"]).encode()).decode())' "$manifest")
adb shell appops set --user 0 com.seyro.vpn ACTIVATE_VPN allow
adb shell am start -W -n com.seyro.vpn/.MainActivity
adb emu gsm voice home
adb emu gsm data home
adb shell settings put global airplane_mode_on 0
adb shell cmd connectivity airplane-mode disable
adb shell svc wifi enable
adb shell svc data enable
# The modem may be registered while no data subscription is active.
adb shell settings put global mobile_data_always_on 1
adb shell svc data disable
adb shell svc data enable
adb shell dumpsys isub > "$dir/subscriptions.txt"
adb shell dumpsys connectivity > "$dir/network-before.txt"
udp_port=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["udp_dns_port"])' "$manifest")
adb shell am instrument -w -e udpDnsPort "$udp_port" -e class 'com.seyro.vpn.ActiveTrafficResourceTest#controlledUdpDns' com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner > "$dir/udp-dns.txt" 2>&1
cat "$dir/udp-dns.txt"
grep -F 'OK (1 test)' "$dir/udp-dns.txt"
# Count fixture replies without treating duplicate UDP retransmissions as missing transactions.
udp_count=$(grep -c '^UDP_DNS ' "$dir/fixture.log" || true)
echo "UDP fixture replies: $udp_count (expected at least 200)"
test "$udp_count" -ge 200
python3 - "$dir/fixture.log" "$dir/udp-dns.txt" <<'PY'
import re, sys, pathlib
server = set(map(int, re.findall(r"^UDP_DNS (\d+) ", pathlib.Path(sys.argv[1]).read_text(), re.M)))
acks = list(map(int, re.findall(r"^SEYRO_FIXTURE_ACK,(\d+)\s*$", pathlib.Path(sys.argv[2]).read_text(), re.M)))
expected = set(range(10000, 10200))
assert len(acks) == 200 and set(acks) == expected, (len(acks), expected-set(acks))
assert server == expected, (expected-server, server-expected)
print("All 200 DNS transaction IDs matched")
PY
adb shell am instrument -w -e class 'com.seyro.vpn.ActiveTrafficResourceTest#parallelDns' com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner > "$dir/parallel-dns.txt" 2>&1
cat "$dir/parallel-dns.txt"
grep -F 'OK (1 test)' "$dir/parallel-dns.txt"
adb shell am instrument -w -e networkStress true -e class com.seyro.vpn.AndroidRealityRecoveryTest -e tcp "$tcp" -e xhttp "$xhttp" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner > "$report" 2>&1 &
test_pid=$!
stage() {
  local limit="${2:-210}"
  for i in $(seq 1 "$limit"); do
    grep -Fq "SEYRO_REALITY_STAGE,$1" "$report" && return
    if ! kill -0 "$test_pid" 2>/dev/null; then
      # Instrumentation may finish between the first grep and the liveness check.
      # Re-read its final output before declaring a missing stage.
      grep -Fq "SEYRO_REALITY_STAGE,$1" "$report" && return 0
      cat "$report"
      return 1
    fi
    sleep 1
  done
  cat "$report"
  return 1
}
control() {
  rm -f "$dir/manifest.ack"
  printf '%s\n' "$1" > "$dir/command.tmp"
  mv "$dir/command.tmp" "$dir/manifest.command"
  for i in $(seq 1 100); do
    if [ -f "$dir/manifest.ack" ] && [ "$(cat "$dir/manifest.ack")" = "$1" ]; then return; fi
    kill -0 "$fixture"
    sleep .2
  done
  return 1
}
restore_wifi() {
  local label="$1"
  adb shell svc wifi enable
  # Wi-Fi enable is asynchronous; wait for the radio before associating.
  local ready=0
  for attempt in $(seq 1 30); do
    adb shell cmd wifi status > "$dir/wifi-$label.txt"
    if grep -q 'Wifi is enabled' "$dir/wifi-$label.txt"; then ready=1; break; fi
    sleep 1
  done
  test "$ready" = 1
  adb shell cmd wifi connect-network AndroidWifi open | tee "$dir/wifi-connect-$label.txt"
  ready=0
  for attempt in $(seq 1 60); do
    adb shell cmd wifi status > "$dir/wifi-$label.txt"
    if grep -q 'Supplicant state: COMPLETED' "$dir/wifi-$label.txt" && grep -q 'AndroidWifi' "$dir/wifi-$label.txt"; then ready=1; break; fi
    sleep 1
  done
  test "$ready" = 1
}
stage TCP_CONNECTED
grep -E 'accepted .*:443' "$dir/server-tcp.access"
test ! -s "$dir/server-xhttp.access"
control 'stop tcp'
stage XHTTP_CONNECTED
grep -E 'accepted .*:443' "$dir/server-xhttp.access"
control 'start tcp'
# Count the newly restarted server's access entries before the second outage.
before=$(grep -Ec 'accepted .*:443' "$dir/server-tcp.access" || true)
control 'stop xhttp'
stage TCP_RECOVERED
after=$(grep -Ec 'accepted .*:443' "$dir/server-tcp.access" || true)
test "$after" -gt "$before"
stage NETWORK_SWITCH_READY
adb shell dumpsys telephony.registry > "$dir/pre-switch-telephony.txt"
adb shell svc wifi disable
adb shell dumpsys telephony.registry > "$dir/cellular-telephony.txt"
adb shell dumpsys connectivity > "$dir/cellular-connectivity.txt"
stage CELLULAR_RECOVERED
restore_wifi initial
stage WIFI_RECOVERED
for cycle in 1 2 3; do
  stage "LTE_READY,$cycle"
  adb emu network speed lte
  adb shell svc wifi disable
  stage "LTE_TRAFFIC,$cycle"
  adb shell dumpsys telephony.registry > "$dir/lte-$cycle.txt"
  # A speed profile alone does not establish the radio technology.
  grep -E 'getRilDataRadioTechnology=14\(LTE\)' "$dir/lte-$cycle.txt"
  restore_wifi "lte-$cycle"
  stage "LTE_WIFI_RECOVERED,$cycle"
done
adb shell svc wifi disable
adb shell svc data disable
stage OFFLINE_CONFIRMED
restore_wifi outage
adb shell svc data enable
stage NETWORK_RECOVERED
stage SOAK_COMPLETE,30, 1900
stage SOAK_COMPLETE,60, 3700
stage STOPPED
wait "$test_pid"
test_pid=
cat "$report"
grep -F 'OK (1 test)' "$report"
