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

# Follow the actual UI flow instead of bypassing login and character creation.
tap_text() {
  local label="$1"
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  local coords
  coords="$(adb shell cat /sdcard/window.xml 2>/dev/null | tr -d '\r' | python3 -c '
import sys, xml.etree.ElementTree as ET, re
label=sys.argv[1]
try:
    root=ET.fromstring(sys.stdin.read())
except Exception:
    raise SystemExit(1)
for node in root.iter("node"):
    if node.attrib.get("text")==label or node.attrib.get("content-desc")==label:
        nums=[int(v) for v in re.findall(r"-?\d+",node.attrib.get("bounds",""))]
        if len(nums)==4:
            print((nums[0]+nums[2])//2, (nums[1]+nums[3])//2)
            raise SystemExit(0)
raise SystemExit(1)
' "$label" || true)"
  if [ -z "$coords" ]; then
    echo "Could not locate UI text: $label"
    adb exec-out screencap -p > "artifacts/missing-${label}.png" || true
    return 1
  fi
  echo "Tap UI text [$label] at $coords"
  adb shell input tap $coords
  sleep 1
}
tap_first_edit() {
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  local coords
  coords="$(adb shell cat /sdcard/window.xml 2>/dev/null | tr -d '\r' | python3 -c '
import sys, xml.etree.ElementTree as ET, re
try:
    root=ET.fromstring(sys.stdin.read())
except Exception:
    raise SystemExit(1)
for node in root.iter("node"):
    if node.attrib.get("class","").endswith("EditText"):
        nums=[int(v) for v in re.findall(r"-?\d+",node.attrib.get("bounds",""))]
        if len(nums)==4:
            print((nums[0]+nums[2])//2, (nums[1]+nums[3])//2)
            raise SystemExit(0)
raise SystemExit(1)
' || true)"
  if [ -z "$coords" ]; then echo "Could not locate character-name input"; return 1; fi
  adb shell input tap $coords
}

adb shell am start -n com.example.mir2tester/.Mir2LoginActivity
sleep 5
adb shell pidof com.example.mir2tester
adb exec-out screencap -p > artifacts/startup-selection.png
adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/window.xml > artifacts/selection-ui.xml

# The CI runner does not inherit the tester's private phone-local 10th-anniversary Data folder.
# Only run the image-backed flow when the real paired WIL/WIX libraries were provisioned.
if ! adb shell 'find /sdcard/mir2 -type f -iname "Prguse.wil" -size +1080c | grep -q . &&
                find /sdcard/mir2 -type f -iname "Prguse.wix" -size +48c | grep -q . &&
                find /sdcard/mir2 -type f -iname "ChrSel.wil" -size +1080c | grep -q . &&
                find /sdcard/mir2 -type f -iname "ChrSel.wix" -size +48c | grep -q .'; then
  echo "SKIP: real 10th-anniversary Prguse/ChrSel WIL+WIX assets are not present on this CI emulator."
  echo "Startup screenshot and resource diagnostics are retained; this is not a visual acceptance pass."
  adb logcat -d -t 2500 > artifacts/logcat.txt
  exit 0
fi

# Single-player -> simulated login -> server selection -> gate -> character selection.
tap_text "单机游戏"
sleep 7
adb exec-out screencap -p > artifacts/character-selection.png
adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/window.xml > artifacts/character-selection-ui.xml

# Create one deterministic test character through the in-app dialog.
tap_text "创建人物"
sleep 1
tap_first_edit
adb shell input text "EmuHero"
tap_text "确定"
sleep 2
adb exec-out screencap -p > artifacts/character-created.png

# Enter game and acknowledge the simulated notice.
tap_text "开始"
sleep 2
adb exec-out screencap -p > artifacts/game-notice.png
tap_text "确定"
sleep 6
adb shell pidof com.example.mir2tester
adb shell wm size > artifacts/display-size.txt
adb shell wm density > artifacts/display-density.txt
adb exec-out screencap -p > artifacts/game-viewport.png

# Emulator does not have the phone-local 10th-anniversary resource folder.
# Exercise joystick input anyway and preserve resource-load diagnostics.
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
adb logcat -d -t 4000 > artifacts/logcat.txt
