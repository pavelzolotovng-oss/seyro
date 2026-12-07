#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-results/fullscreen
cleanup() {
  adb shell wm size reset || true
  adb shell wm density reset || true
  adb shell settings put system font_scale 1.0 || true
  adb shell settings put secure font_weight_adjustment 0 || true
  adb shell cmd uimode night auto || true
}
trap cleanup EXIT
adb shell wm density 160
widths=("$@")
if [ "${#widths[@]}" -eq 0 ]; then widths=(320 360 412 600 840); fi
for width in "${widths[@]}"; do
  case "$width" in 320|360|412|600|840) ;; *) exit 1 ;; esac
  adb shell wm size "${width}x900"
  for scale in 1.0 1.15 1.3 1.5 2.0; do
    adb shell settings put system font_scale "$scale"
    for weight in 0 300; do
      adb shell settings put secure font_weight_adjustment "$weight"
      for theme in no yes; do
        adb shell cmd uimode night "$theme"
        adb shell am force-stop com.seyro.vpn
        name="$width-$scale-$weight-$theme"
        adb shell am instrument -w -e class com.seyro.vpn.FullscreenLayoutTest,com.seyro.vpn.UpdateProgressLayoutTest -e width "$width" -e scale "$scale" -e weight "$weight" -e night "$theme" com.seyro.vpn.test/androidx.test.runner.AndroidJUnitRunner | tee "emulator-results/fullscreen/$name.txt"
        grep -F 'OK (2 tests)' "emulator-results/fullscreen/$name.txt"
      done
    done
  done
done
test "$(find emulator-results/fullscreen -name '*.txt' | wc -l)" -eq "$((20 * ${#widths[@]}))"
