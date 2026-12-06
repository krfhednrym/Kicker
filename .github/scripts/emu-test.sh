#!/usr/bin/env bash
# Runs on an Android 10 (API 29) emulator: installs the APK, walks through the
# welcome screens, then dumps the crash log so the real stack trace is visible.
set -u
PKG=com.lechixy.kicker.debug
OUT=emu-out
mkdir -p "$OUT"

APK=$(find apk -name '*universal*.apk' | head -1)
echo "APK: $APK"
adb install -r "$APK" || { echo "INSTALL FAILED"; exit 0; }

adb logcat -c
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

# tap_text "regex" timeout_seconds  -> taps the first node whose text/desc matches
tap_text() {
  local pattern="$1" timeout="${2:-30}" waited=0
  while [ "$waited" -lt "$timeout" ]; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
    if python3 - "$pattern" "$OUT/ui.xml" > "$OUT/tap.txt" 2>/dev/null <<'PY'
import re, sys, xml.etree.ElementTree as ET
pat = re.compile(sys.argv[1], re.I)
for n in ET.parse(sys.argv[2]).iter('node'):
    label = (n.get('text') or '') + ' ' + (n.get('content-desc') or '')
    if pat.search(label) and n.get('enabled') == 'true':
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
sys.exit(1)
PY
    then
      read -r X Y < "$OUT/tap.txt"
      echo "TAP '$pattern' at $X,$Y"
      adb shell input tap "$X" "$Y"
      return 0
    fi
    sleep 3; waited=$((waited + 3))
  done
  echo "NOT FOUND within ${timeout}s: '$pattern'"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "$OUT/ui-notfound.xml" >/dev/null 2>&1
  return 1
}

alive() { adb shell pidof "$PKG" >/dev/null 2>&1 && echo "PROCESS ALIVE" || echo "PROCESS DEAD"; }

alive
tap_text "Get started" 90; sleep 3; alive
tap_text "Skip for now" 30; sleep 3; alive
tap_text "^Continue" 30; sleep 3; alive
tap_text "Open (the )?app|Open Kicker|Start" 30; sleep 5; alive
sleep 15
alive
# Visit the other bottom tabs so a crash on any of them shows up in the log too.
for tab in "^Search$" "^Browse$" "^Following$" "^You$" "^Home$"; do
  tap_text "$tab" 15 && { sleep 4; alive; }
done
sleep 5
alive
adb exec-out screencap -p > "$OUT/final.png"
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml "$OUT/ui-final.xml" >/dev/null 2>&1
echo "================ VISIBLE TEXT ON FINAL SCREEN ================"
python3 - "$OUT/ui-final.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
seen = []
for n in ET.parse(sys.argv[1]).iter('node'):
    for key in ('text', 'content-desc'):
        v = (n.get(key) or '').strip()
        if v and v not in seen:
            seen.append(v)
            print(f"{key}: {v} | class={n.get('class')} clickable={n.get('clickable')} bounds={n.get('bounds')}")
print('total distinct labels:', len(seen))
PY
echo "================ END VISIBLE TEXT ================"

adb logcat -d -b all > "$OUT/logcat-all.txt"
adb logcat -d -b crash > "$OUT/logcat-crash.txt"
echo "================ CRASH BUFFER ================"
cat "$OUT/logcat-crash.txt"
echo "================ FATAL / ANR / package lines ================"
grep -n -E "FATAL EXCEPTION|AndroidRuntime|ANR in|Process: $PKG|has died|NoSuchMethodError|NoClassDefFoundError|NoSuchFieldError|AbstractMethodError|IncompatibleClassChangeError" "$OUT/logcat-all.txt" | head -60
echo "================ END ================"
exit 0
