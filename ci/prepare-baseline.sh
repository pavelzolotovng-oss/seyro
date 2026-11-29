#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-results
# Fail closed on API errors. Only an absent channel or non-newer run uses a synthetic fixture.
gh api --paginate "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '.[] | select(.tag_name == "seyro-alpha") | .assets[].name' > "$RUNNER_TEMP/channel-assets"
if grep -Fxq version.json "$RUNNER_TEMP/channel-assets"; then
  gh release download seyro-alpha --pattern version.json --output "$RUNNER_TEMP/baseline.json" --clobber
  code="$(jq -er '.versionCode | select(type == "number" and . >= 1 and floor == .)' "$RUNNER_TEMP/baseline.json")"
  if [ "$code" -lt "$SEYRO_VERSION_CODE" ]; then
    url="$(jq -er '.apkUrl' "$RUNNER_TEMP/baseline.json")"
    hash="$(jq -er '.sha256' "$RUNNER_TEMP/baseline.json")"
    prefix="https://github.com/$GITHUB_REPOSITORY/releases/download/"
    [[ "$url" == "$prefix"* ]]
    asset="${url#"$prefix"}"
    [[ "$asset" =~ ^alpha-[0-9]+-[0-9]+/seyro\.apk$ ]]
    [[ "$hash" =~ ^[a-fA-F0-9]{64}$ ]]
    gh release download "${asset%/*}" --pattern seyro.apk --output baseline.apk
    printf '%s  baseline.apk\n' "${hash,,}" | sha256sum -c -
    tools_dir="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
    "$tools_dir/apksigner" verify baseline.apk
    signer() { "$tools_dir/apksigner" verify --print-certs "$1" | awk '/^[[:space:]]*(Signer #1|V[0-9]+ Signer):? certificate SHA-256 digest:/ {print $NF}'; }
    old="$(signer baseline.apk)"
    new="$(signer seyro.apk)"
    test -n "$old" && test "$old" = "$new"
    "$tools_dir/aapt" dump badging baseline.apk | grep -F "package: name='com.seyro.vpn' versionCode='$code'"
    echo "published baseline $code" | tee emulator-results/baseline.txt
    exit 0
  fi
fi
test "$SEYRO_VERSION_CODE" -gt 1
SEYRO_VERSION_CODE="$((SEYRO_VERSION_CODE - 1))" gradle --no-daemon :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk baseline.apk
echo "synthetic baseline: no older published channel version" | tee emulator-results/baseline.txt
