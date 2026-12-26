#!/usr/bin/env bash
# Runs the prototype on the booted emulator without anyone at the screen, and leaves pictures, window lists and its
# report in $OUT. $1 is desktop or tablet.
set -uo pipefail
KIND=$1; A="$ANDROID_HOME/platform-tools/adb"; OUT="$EMULATOR_DIR"; P=com.valghora.shrimpl.proto; mkdir -p "$OUT"
n=0
shot() { n=$((n + 1)); $A exec-out screencap -p > "$OUT/$(printf %02d $n)-$1.png"; }
windows() { echo "== $1"; $A shell dumpsys activity activities | grep -E "^ *\* Task\{|mBounds=|\* Hist|visible=true" | grep -E "proto|Bounds" | cut -c1-220; }
host() { $A shell "am start -n $P/.HostActivity --es press '$1'" > /dev/null; }
site() { $A shell "am start -a android.intent.action.VIEW -d site:$1 -n $P/.SiteActivity --es press '$2' --es from adb" > /dev/null; }
open() { $A shell "am start -a android.intent.action.VIEW -d site:$1 -n $P/.SiteActivity --es url 'http://localhost:18080/?site=$1' --es from adb" > /dev/null; }
# SiteActivity isn't exported, so its intents need root, which these images give.
$A root; sleep 5; $A wait-for-device
$A shell wm size; $A shell wm density; $A shell getprop ro.build.fingerprint; $A shell pm list features | grep -E "pc|freeform|desktop"
$A shell dumpsys webviewupdate | grep -iE "current webview" ; $A shell device_config list 2>/dev/null | grep -iE "desktop|webapp_minter" | head -40
$A install -r prototype/host/build/outputs/apk/debug/host-debug.apk; $A install -r prototype/plugin/build/outputs/apk/debug/plugin-debug.apk
for p in POST_NOTIFICATIONS ACCESS_LOCAL_NETWORK; do $A shell pm grant $P android.permission.$p; done

$A shell am start -n $P/.HostActivity; sleep 12; shot home
if [ "$KIND" = titlebar ]; then
  host "Open Apple pie"; sleep 20; shot title-light; $A shell cmd uimode night yes; sleep 6; shot title-dark; $A shell cmd uimode night no; sleep 4
  host "Tile test pages"; sleep 40; shot four-titles
  $A shell uiautomator dump --windows /sdcard/w.xml; $A pull /sdcard/w.xml "$OUT/windows-titles.xml" > /dev/null
  find_text() { python3 -I - "$OUT/$1.xml" "$2" <<'P'
import re, sys
found = []
for n in re.findall(r'<node [^>]*>', open(sys.argv[1], errors='ignore').read()):
    a = dict(re.findall(r'([\w-]+)="([^"]*)"', n)); w = a.get('text', '') + '|' + a.get('content-desc', '')
    if re.search(sys.argv[2], w) and 'launcher' in a.get('package', ''):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', a['bounds'])); found.append(((y1 + y2) // 2, (x1 + x2) // 2, w))
found.sort(); print(found, file=sys.stderr)
if found: print(found[-1][1], found[-1][0])
P
  }
  dump() { $A shell uiautomator dump --windows /sdcard/w.xml > /dev/null; $A pull /sdcard/w.xml "$OUT/$1.xml" > /dev/null; }
  dump taskbar; XY=$(find_text taskbar 'Shrimpl Prototype'); echo "taskbar icon at $XY"
  # A finger held on the icon opens the menu a right-click does.
  menu() { $A shell input touchscreen swipe $XY $XY 1500; sleep 3; shot "$1"; dump "$1"; }
  menu menu-1; M=$(find_text menu-1 '[Nn]ew [Ww]indow'); echo "New Window at $M"
  if [ -n "$M" ]; then $A shell input touchscreen tap $M; sleep 8; shot after-new-window; windows "after New Window"; menu menu-2; fi
  M=$(find_text menu-2 '[Mm]anage [Ww]indows'); echo "Manage Windows at $M"
  if [ -n "$M" ]; then $A shell input touchscreen tap $M; sleep 4; shot manage-windows; $A shell am start -n $P/.HostActivity > /dev/null; sleep 4; menu menu-3; fi
  M=$(find_text menu-3 '^\|?Close'); echo "Close at $M"
  if [ -n "$M" ]; then $A shell input touchscreen tap $M; sleep 6; shot after-close; windows "after Close"; fi
  $A shell am start -n $P/.HostActivity > /dev/null; sleep 4; host "Open Blueberry at 600 x 800"; sleep 12; shot title-narrow
  $A logcat -d -v time > "$OUT/logcat.txt"; grep "I/Proto " "$OUT/logcat.txt" | cut -c1-260
  exit 0
fi
host "Open Apple pie"; sleep 20; shot default-size; windows "default size, opened from Shrimpl"
host "Tile test pages"; sleep 40; shot four-test-pages; windows "four test pages"
# The second look: each site again, for what its worker, cache and storage kept.
for s in a b c d; do open $s; sleep 5; done
site a Popup; sleep 6; shot popup; $A shell input keyevent BACK
$A shell cmd uimode night yes; sleep 6; shot dark; $A shell cmd uimode night no
if [ "$KIND" = desktop ]; then
  host "Tile real sites"; sleep 60; shot four-real-sites; windows "four real sites"
  $A shell dumpsys meminfo $P:sites | head -40; $A shell dumpsys meminfo | grep -iE "proto|sandboxed|webview|Free RAM|Used RAM" | head -30
  $A shell input keyevent RECENT_APPS; sleep 6; shot recents; $A shell input keyevent RECENT_APPS; sleep 3
  $A shell input keycombination ALT_LEFT TAB; sleep 1; shot alt-tab
  # The taskbar's icon: a click, then a right-click's menu.
  for w in 1 2; do $A shell uiautomator dump --windows /sdcard/w.xml; $A pull /sdcard/w.xml "$OUT/windows-$w.xml" > /dev/null; sleep 1; done
  tap() { python3 -I - "$OUT/windows-2.xml" "$1" <<'P'
import re, sys
found = []
for n in re.findall(r'<node [^>]*>', open(sys.argv[1], errors='ignore').read()):
    a = dict(re.findall(r'([\w-]+)="([^"]*)"', n)); w = a.get('text', '') + '|' + a.get('content-desc', '')
    if re.search(sys.argv[2], w) and 'launcher' in a.get('package', ''):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', a['bounds'])); found.append(((y1 + y2) // 2, (x1 + x2) // 2, w))
found.sort()
if found: print(found[-1][1], found[-1][0]); print('tap', found, file=sys.stderr)
P
  }
  dump() { $A shell uiautomator dump --windows /sdcard/w.xml > /dev/null; $A pull /sdcard/w.xml "$OUT/windows-2.xml" > /dev/null; cp "$OUT/windows-2.xml" "$OUT/windows-$1.xml"; }
  XY=$(tap 'Shrimpl Prototype'); echo "taskbar icon at $XY"
  if [ -n "$XY" ]; then
    $A shell input mouse tap $XY; sleep 4; shot taskbar-click; dump click; $A shell input keyevent BACK; sleep 2
    menu() { $A shell input mouse swipe $XY $XY 1500; sleep 3; dump menu; }
    menu; shot taskbar-menu
    M=$(tap 'New [Ww]indow'); echo "New Window at $M"; if [ -n "$M" ]; then $A shell input mouse tap $M; sleep 8; shot after-new-window; windows "after New Window"; menu; fi
    M=$(tap 'Manage [Ww]indows'); echo "Manage Windows at $M"; if [ -n "$M" ]; then $A shell input mouse tap $M; sleep 4; shot manage-windows; $A shell input keyevent BACK; sleep 2; menu; fi
    M=$(tap '^\|?Close|Close\|'); echo "Close at $M"; if [ -n "$M" ]; then $A shell input mouse tap $M; sleep 6; shot after-close; windows "after Close"; fi
  fi
  $A shell am start -n $P/.HostActivity; sleep 5
  host "Tile test pages"; sleep 40; windows "before the crash"; site a "Crash all"; sleep 12; shot after-crash; windows "after the crash"
  host "Open Blueberry at 600 x 800"; sleep 12; shot asked-size; windows "Blueberry at 600 x 800 dp"
fi
host "Approve and run the automatic checks"; sleep 40
# Covered for four minutes by an app that fills the screen, so a pause by Android has time to come.
host "Long work"; sleep 8; $A shell am start --windowingMode 1 -a android.settings.SETTINGS; sleep 4; shot covered
for i in $(seq 1 24); do sleep 10; $A shell "dumpsys activity processes | grep -A40 'ProcessRecord.*proto.plugin' | grep -m1 -oE 'isFrozen=[a-z]*'" ; done | uniq -c
$A shell am start -n $P/.HostActivity; sleep 90
$A shell cat /data/data/$P/files/report.txt | tee "$OUT/report.txt"
$A logcat -d -v time > "$OUT/logcat.txt"
