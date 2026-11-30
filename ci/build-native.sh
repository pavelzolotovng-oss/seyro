#!/usr/bin/env bash
set -euo pipefail
root="$PWD"
work="$(mktemp -d)"
git clone --depth 1 --branch v26.11.9 https://github.com/XTLS/libXray.git "$work/libXray"
cd "$work/libXray"
go mod download github.com/xtls/xray-core
core="$(go list -m -f '{{.Dir}}' github.com/xtls/xray-core)"
cp -a "$core" "$work/Xray-core"
chmod -R u+w "$work/Xray-core"
python3 "$root/ci/patch-tun.py" "$work/Xray-core/proxy/tun/tun_android.go"
go mod edit -replace "github.com/xtls/xray-core=$work/Xray-core"
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261011034528-197770444867
go install golang.org/x/mobile/cmd/gobind@v0.0.0-20261011034528-197770444867
export PATH="$(go env GOPATH)/bin:$PATH"
gomobile init
gomobile bind -target android -androidapi 26 -trimpath '-ldflags=-checklinkname=0 -s -w -buildid= -extldflags=-Wl,-z,max-page-size=16384'
mkdir -p "$root/app/libs"
cp libXray.aar "$root/app/libs/libxray.aar"
unzip -t "$root/app/libs/libxray.aar"
