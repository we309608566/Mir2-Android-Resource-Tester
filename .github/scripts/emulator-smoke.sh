#!/usr/bin/env bash
set -euxo pipefail
mkdir -p artifacts
adb wait-for-device
for attempt in $(seq 1 60); do
  boot="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [ "$boot" = "1" ]; then break; fi
  sleep 5
done
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1"
package_ready=0
for attempt in $(seq 1 60); do
  package_output="$(adb shell cmd package list packages 2>&1 | tr -d '\r' || true)"
  if printf '%s' "$package_output" | grep -q '^package:'; then
    package_ready=1
    break
  fi
  echo "Waiting for Android PackageManager service ($attempt/60): $package_output"
  sleep 5
done
if [ "$package_ready" -ne 1 ]; then
  adb shell service list > artifacts/services-not-ready.txt 2>&1 || true
  adb logcat -b all -d -t 5000 > artifacts/logcat-package-manager-not-ready.txt || true
  echo "Android PackageManager service did not become ready"
  exit 1
fi
installed=0
for attempt in 1 2 3; do
  adb reconnect || true
  adb wait-for-device
  if adb install --no-streaming -r app/build/outputs/apk/debug/app-debug.apk; then
    installed=1
    break
  fi
  adb logcat -d -t 2000 > "artifacts/install-attempt-${attempt}.log" || true
  sleep 15
done
if [ "$installed" -ne 1 ]; then
  adb shell dumpsys package > artifacts/package-dumpsys.txt 2>&1 || true
  adb logcat -b all -d -t 5000 > artifacts/logcat-install-failure.txt || true
  exit 1
fi
adb shell appops set com.example.mir2tester MANAGE_EXTERNAL_STORAGE allow || true
adb shell mkdir -p /sdcard/mir2
adb shell am force-stop com.example.mir2tester
adb shell am start -n com.example.mir2tester/.Mir2LoginActivity
sleep 8
adb shell pidof com.example.mir2tester
adb exec-out screencap -p > artifacts/startup.png
adb shell am force-stop com.example.mir2tester
adb shell am start -n com.example.mir2tester/.Mir2GameActivity
sleep 5
adb shell pidof com.example.mir2tester
adb shell wm size > artifacts/display-size.txt
adb shell wm density > artifacts/display-density.txt
adb exec-out screencap -p > artifacts/game-viewport.png
size="$(adb shell wm size | awk -F': ' '/Physical size/ {print $2}' | tr -d '\r')"
density="$(adb shell wm density | awk -F': ' '/Physical density/ {print $2}' | tr -d '\r')"
width="${size%x*}"
height="${size#*x}"
dp_scale="$(awk -v d="$density" 'BEGIN { printf "%.4f", d/160 }')"
joy_x="$(awk -v d="$dp_scale" 'BEGIN { printf "%d", 112*d }')"
joy_y="$(awk -v h="$height" -v d="$dp_scale" 'BEGIN { printf "%d", h-112*d }')"
walk_x="$(awk -v x="$joy_x" -v d="$dp_scale" 'BEGIN { printf "%d", x+30*d }')"
run_x="$(awk -v x="$joy_x" -v d="$dp_scale" 'BEGIN { printf "%d", x+58*d }')"
adb shell input swipe "$joy_x" "$joy_y" "$walk_x" "$joy_y" 700
adb exec-out screencap -p > artifacts/game-walk-input.png
adb shell input swipe "$joy_x" "$joy_y" "$run_x" "$joy_y" 700
adb exec-out screencap -p > artifacts/game-run-input.png
adb logcat -d -t 2500 > artifacts/logcat.txt
