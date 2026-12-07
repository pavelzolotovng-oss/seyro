#!/usr/bin/env bash
set -euo pipefail
root="$PWD"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
git clone --depth 1 --branch v26.11.9 https://github.com/XTLS/libXray.git "$work/libXray"
cd "$work/libXray"
download_modules() {
  local attempt
  for attempt in 1 2 3; do
    if go mod download "$@"; then return 0; fi
    if [ "$attempt" -lt 3 ]; then sleep "$((attempt * 5))"; fi
  done
  return 1
}
download_modules github.com/xtls/xray-core
core="$(go list -m -f '{{.Dir}}' github.com/xtls/xray-core)"
cp -a "$core" "$work/Xray-core"
chmod -R u+w "$work/Xray-core"
python3 "$root/ci/patch-tun.py" "$work/Xray-core/proxy/tun/tun_android.go"
go mod edit -replace "github.com/xtls/xray-core=$work/Xray-core"
# Fetch dependencies before running tests; never retry or suppress test failures.
(cd "$work/Xray-core" && download_modules)
download_modules
# Mandatory native timer tests, including the upstream suite and race detector.
(cd "$work/Xray-core" && go test -race -count=1 -v ./common/signal ./proxy/tun)
# Mandatory isolated wire-level Reality tests using the same pinned core.
(cd "$work/Xray-core" && go build -o "$work/xray-fixture" ./main)
python3 -m py_compile "$root/ci/reality-network.py"
python3 "$root/ci/reality-network.py" "$work/xray-fixture"
cp "$work/xray-fixture" "$root/xray-fixture"
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261011034528-197770444867
go install golang.org/x/mobile/cmd/gobind@v0.0.0-20261011034528-197770444867
export PATH="$(go env GOPATH)/bin:$PATH"
gomobile init
cp "$root/ci/socket-diagnostics.go" ./seyro_socket_diagnostics.go
gomobile bind -target android -androidapi 26 -trimpath '-ldflags=-checklinkname=0 -s -w -buildid= -extldflags=-Wl,-z,max-page-size=16384'
mkdir -p "$root/app/libs"
cp libXray.aar "$root/app/libs/libxray.aar"
unzip -t "$root/app/libs/libxray.aar"

# Cross-compile the ownership regression test for the x86_64 CI emulator.
ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
test -n "$ndk"
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/x86_64-linux-android26-clang"
test -x "$cc"
cd "$work/Xray-core"
GOOS=android GOARCH=amd64 CGO_ENABLED=1 CC="$cc" go test -c -o "$root/tun-ownership.test" ./proxy/tun
