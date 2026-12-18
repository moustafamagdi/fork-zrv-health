#!/bin/bash
# Installs the published APK on a fresh emulator exactly as a user would get it, opens it,
# starts the demo car, visits every tab and checks nothing crashed. Saves screenshots.
set -u
GROUPS_OPEN=
API=$1; OUT=reports/api-$API; mkdir -p "$OUT"
PKG=com.obdreader.app
log() { echo "$*" | tee -a "$OUT/result.txt"; }

adb wait-for-device
# Emulators often show "Pixel Launcher isn't responding" just after booting. Hide system error
# dialogs (app crashes are still caught from the log) and give the launcher time to settle.
adb shell settings put global hide_error_dialogs 1
sleep 20
adb shell input keyevent KEYCODE_HOME
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb logcat -c

# Newer Android (17) can still be starting its system services after "boot completed":
# wait until the package installer answers, then install, trying again if it isn't ready.
for i in $(seq 1 60); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && adb shell pm path android > /dev/null 2>&1 && break
  sleep 5
done
INSTALLED=0
for i in 1 2 3 4 5; do
  if adb install OBD2Reader.apk > "$OUT/install.txt" 2>&1; then INSTALLED=1; break; fi
  grep -q "Can't find service\|not enough space" "$OUT/install.txt" || break
  sleep 15
done
if [ $INSTALLED = 1 ]; then log "install: OK"; else log "install: FAILED $(tail -1 "$OUT/install.txt")"; exit 1; fi
adb shell dumpsys package $PKG | grep -E "versionName|versionCode|targetSdk" | head -3 | sed 's/^ */  /' | tee -a "$OUT/result.txt"

# -W waits for the app to draw; on a stuck emulator that can hang, so don't wait more than a minute.
timeout 60 adb shell am start -W -n $PKG/.MainActivity > /dev/null
sleep 6
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
# Dismiss a permission or notification prompt if Android shows one.
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml"
  local b=$(python3 - "$1" "$OUT/ui.xml" <<'PY'
import re, sys
want, path = sys.argv[1].lower(), sys.argv[2]
xml = open(path, encoding='utf-8', errors='ignore').read()
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = (re.search(r' text="([^"]*)"', n) or [None, ''])[1].lower()
    d = (re.search(r'content-desc="([^"]*)"', n) or [None, ''])[1].lower()
    # Since Material 1.14 an empty text box reports its label as a hint, not as its text.
    h = (re.search(r' hint="([^"]*)"', n) or [None, ''])[1].lower()
    if t == want or d == want or h == want or (want in t and len(t) < len(want) + 12):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; sleep 1; return 0; fi
  return 1
}
# Taps the first on-screen item whose text or label is exactly $1 (any case): "Day" must not find "Day and night".
tap_exact() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml"
  local b=$(python3 - "$1" "$OUT/ui.xml" <<'PY'
import re, sys
want, path = sys.argv[1].lower(), sys.argv[2]
xml = open(path, encoding='utf-8', errors='ignore').read()
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = (re.search(r' text="([^"]*)"', n) or [None, ''])[1].lower()
    d = (re.search(r'content-desc="([^"]*)"', n) or [None, ''])[1].lower()
    if t == want or d == want:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; sleep 1; return 0; fi
  return 1
}
# The Style list (2.5.34) has one row per layout, and the chosen layout's colours as chips under
# its row: the liveries by name, or Day and Night. So a style is picked in two steps: its layout's
# row (a new layout redraws the screen and opens the list again on it), then its colour, which
# closes the list. Tapping the colour already chosen closes it too. A layout with one look
# (Atomic gauges, the Field units: 2.5.34) has no colours under it: its row picks it and closes the list.
style_layout() {
  case "$1" in
    Asphalt|Endurance|Kerb|"Pit lane"|Drift|Apex|"British racing") echo "Classic";;
    *" day") echo "${1% day}";; *" night") echo "${1% night}";; *) echo "$1";;
  esac
}
style_look() {
  case "$1" in
    Asphalt|Endurance|Kerb|"Pit lane"|Drift|Apex|"British racing") echo "$1";;
    *" day"|"Rally stage") echo "Day";;
    # One look by day and by night: the layout's row is all there is (the list closes).
    "Atomic gauges"|"Field unit"|"Field unit Mk II") echo "";;
    *) echo "Night";;
  esac
}
# The list opens scrolled to the chosen layout, so a row can be above or below. Scroll up only
# until the list's top ("Day and night") shows: past it, a swipe would drag the sheet closed.
list_find() {   # $1 exact text in the open Style list: taps it
  local i
  tap_exact "$1" && return 0
  for i in 1 2 3 4 5 6; do
    grep -q 'text="Day and night"' "$OUT/ui.xml" && break
    adb shell input swipe 540 900 540 1500 300; sleep 1
    tap_exact "$1" && return 0
  done
  for i in 1 2 3 4 5 6; do adb shell input swipe 540 1800 540 700 300; sleep 1; tap_exact "$1" && return 0; done
  return 1
}
list_pick() {   # $1 style name, with the Style list open
  local lay look
  lay=$(style_layout "$1"); look=$(style_look "$1")
  list_find "$lay" || return 1
  sleep 5
  [ -n "$look" ] || return 0
  list_find "$look"
}
# Opens the Style list: by its name, or else by its view id (when the screen can't be read while
# gauges move, or something else came to the front).
open_style() {
  local XY
  tap_text "Style" && return 0
  app_front; scroll_top
  XY=$(view_center themeButton); [ -n "$XY" ] || return 1
  adb shell input tap $XY; sleep 1
}
# Taps the view with the app's id $1, for text boxes whose label the screen dump leaves out.
tap_id() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml"
  local b=$(python3 - "$PKG:id/$1" "$OUT/ui.xml" <<'PY'
import re, sys
want, path = sys.argv[1], sys.argv[2]
xml = open(path, encoding='utf-8', errors='ignore').read()
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    if f'resource-id="{want}"' in n:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; sleep 1; return 0; fi
  return 1
}
alive() { adb shell pidof $PKG > /dev/null; }
# Copies a file the app made to $3. Debug builds: straight from the app's own folder (run-as).
# Release builds can't be read that way, so look where the user finds it: Pictures or Movies
# › OBD2 Reader (Android 10 and newer). Prints the copied size, or nothing if not found.
pull_made() {   # $1 name pattern, $2 Pictures|Movies, $3 local file
  local F
  F=$(adb shell run-as $PKG ls cache/exports 2>/dev/null | tr -d '\r' | grep "$1" | tail -1)
  if [ -n "$F" ]; then adb exec-out run-as $PKG cat "cache/exports/$F" > "$3"
  elif [ "$API" -ge 29 ]; then
    F=$(adb shell ls -t "'/sdcard/$2/OBD2 Reader/'" 2>/dev/null | tr -d '\r' | grep "$1" | head -1)
    [ -n "$F" ] && adb pull "/sdcard/$2/OBD2 Reader/$F" "$3" > /dev/null 2>&1
  fi
  [ -s "$3" ] && stat -c %s "$3"
}

tap_contains() {   # taps the first on-screen item whose text contains $1
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml"
  local b=$(python3 - "$1" "$OUT/ui.xml" <<'PY'
import re, sys
want, path = sys.argv[1], sys.argv[2]
xml = open(path, encoding='utf-8', errors='ignore').read()
for n in re.findall(r'<node [^>]*>', xml):
    t = (re.search(r' text="([^"]*)"', n) or [None, ''])[1]
    if want in t:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
  [ -n "$b" ] && adb shell input tap $b && sleep 1 && return 0
  return 1
}
# The app's view hierarchy, written to $1. "dumpsys activity top" usually has it, but Android 10
# often lists only the launcher and search there, or times out on the animating dashboard: then
# ask for the app's own activities by package, and retry once more if that comes back empty too.
app_views() {
  for i in 1 2 3; do
    adb shell dumpsys activity top > "$1" 2>/dev/null
    grep -q "app:id/" "$1" && grep -q "ACTIVITY $PKG/" "$1" && sed -n "/ACTIVITY $PKG\//,\$p" "$1" | grep -q "app:id/" && return 0
    adb shell dumpsys activity $PKG > "$1" 2>/dev/null
    grep -q "app:id/" "$1" && return 0
    sleep 1
  done
  return 1
}
# Centre of a view inside a scrolled page, after scrolling that page all the way down.
view_center_bottom() {   # $1 view id, $2 scrolling page id
  for k in 1 2 3 4 5; do adb shell input swipe 540 2000 540 500 150; done; sleep 2
  app_views "$OUT/views.txt"
  local XY
  XY=$(python3 - "$1" "$2" "$OUT/views.txt" <<'PY'
import re, sys
want, page, path = sys.argv[1], sys.argv[2], sys.argv[3]
stack = []; page_box = None; page_depth = None; content_h = None
for line in open(path, encoding='utf-8', errors='ignore'):
    m = re.search(r'^(\s*)\S+\{[^}]* (-?\d+),(-?\d+)-(-?\d+),(-?\d+)', line)
    if not m: continue
    depth = len(m.group(1)); x1, y1, x2, y2 = map(int, m.groups()[1:])
    while stack and stack[-1][0] >= depth: stack.pop()
    ox = sum(s[1] for s in stack); oy = sum(s[2] for s in stack)
    if page_depth is not None and content_h is None and depth > page_depth: content_h = y2 - y1
    if ('app:id/' + page) in line: page_box = (oy + y1, y2 - y1); page_depth = depth
    stack.append((depth, x1, y1))
    if ('app:id/' + want) in line and page_box:
        scroll = max(0, (content_h or 0) - page_box[1])
        print(ox + (x1 + x2) // 2, oy + (y1 + y2) // 2 - scroll); sys.exit(0)
PY
)
  set -- $XY
  # Right under the status bar a tap doesn't reach the app: pull the page down a known 600px first.
  if [ -n "$XY" ] && [ "$2" -lt 300 ]; then drag_down_600; XY="$1 $(( $2 + 600 ))"; fi
  echo $XY
}

# Fails if a button is missing or squeezed too small to tap (at least 40% of the width or 200 px).
check_button() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui-start.xml"
  python3 - "$1" "$OUT/ui-start.xml" <<'PY'
import re, sys
want, path = sys.argv[1].lower(), sys.argv[2]
xml = open(path, encoding='utf-8', errors='ignore').read()
for n in re.findall(r'<node [^>]*>', xml):
    d = (re.search(r'content-desc="([^"]*)"', n) or [None, ''])[1].lower()
    t = (re.search(r' text="([^"]*)"', n) or [None, ''])[1].lower()
    if want in (d, t):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        sys.exit(0 if (x2 - x1) >= 200 and (y2 - y1) >= 40 else 1)
sys.exit(2)
PY
}
# Size of a view by its id, from the window's view hierarchy. Unlike a UI dump, this works while
# the dashboard is animating live data.
view_width() {
  app_views "$OUT/views.txt"
  python3 - "$1" "$OUT/views.txt" <<'PY'
import re, sys
for line in open(sys.argv[2], encoding='utf-8', errors='ignore'):
    if ('app:id/' + sys.argv[1]) in line:
        m = re.search(r' (-?\d+),(-?\d+)-(-?\d+),(-?\d+) ', line)
        if m:
            x1, y1, x2, y2 = map(int, m.groups()); print(x2 - x1); sys.exit(0)
print(0)
PY
}
# A view's visibility by its id, from the view hierarchy: V (visible), I (invisible) or G (gone).
view_flag() {
  app_views "$OUT/views.txt"
  python3 - "$1" "$OUT/views.txt" <<'PY'
import re, sys
for line in open(sys.argv[2], encoding='utf-8', errors='ignore'):
    if ('app:id/' + sys.argv[1]) in line:
        m = re.search(r'\{[0-9a-f]+ ([VIG])', line)
        if m: print(m.group(1)); sys.exit(0)
print('?')
PY
}
# Where the bottom tabs are, read once while the screen is still: tapping them later works
# even while live data is animating.
remember_tabs() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui-tabs.xml"
  python3 - "$OUT/ui-tabs.xml" <<'PY' > "$OUT/tabs.txt"
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
for n in re.findall(r'<node [^>]*>', xml):
    d = (re.search(r'content-desc="([^"]*)"', n) or [None, ''])[1]
    if d in ('Dashboard', 'Graphs', 'Diagnostics'):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print(d, (x1 + x2) // 2, (y1 + y2) // 2)
PY
}
# Brings the app back to the front if something took it away (a Back too many, a browser, a
# system screen), so later taps can't land on the home screen. Logged, so it shows in the results.
app_front() {
  adb shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -q "$PKG" && return 0
  adb shell dumpsys input_method 2>/dev/null | grep -q "mInputShown=true" && adb shell input keyevent KEYCODE_BACK
  adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 3
  echo "  (brought the app back to the front)" >> "$OUT/result.txt"
}
tap_tab() {
  app_front
  local xy=$(grep "^$1 " "$OUT/tabs.txt" | cut -d' ' -f2-)
  [ -n "$xy" ] && adb shell input tap $xy && sleep 1
}
# Disconnects the demo car, and checks it worked (Demo car shows again): a tap on a busy, slow
# phone can be missed. Does nothing if it's already disconnected.
disconnect_app() {
  for i in 1 2 3; do
    [ "$(view_flag demoButton)" = V ] && return 0
    scroll_top; XY=$(view_center connectButton); [ -n "$XY" ] && adb shell input tap $XY; sleep 3
  done
  [ "$(view_flag demoButton)" = V ]
}
# Connects the demo car, and checks it worked (Demo car is hidden while connected). Closes a
# trip summary or a picture preview first if one is still open over the Dashboard.
connect_demo() {
  for i in 1 2 3; do
    app_front
    [ "$(view_flag demoButton)" = G ] && return 0
    tap_text "Done" > /dev/null 2>&1 || tap_text "Cancel" > /dev/null 2>&1
    # Disconnected, the screen is still, so look for the button by its text (scrolling down a little
    # if it's below the screen, as on a small phone); its position in the view tree is the fallback.
    scroll_top
    if tap_text "Demo car" || { adb shell input swipe 540 1500 540 900 300; sleep 1; tap_text "Demo car"; }; then :
    else
      scroll_top; XY=$(view_center demoButton); set -- $XY
      [ -n "$XY" ] && [ "$2" -lt 2200 ] && adb shell input tap $XY
    fi
    sleep 6
  done
  # The last tap can still be connecting on a slow phone: give it up to 15 more seconds.
  for i in 1 2 3 4 5; do [ "$(view_flag demoButton)" = G ] && return 0; sleep 3; done
  return 1
}
# Measures a view's width until it's at least $2 px or $3 seconds have passed; prints the last
# width. It runs in $( ), so the longest wait is kept in a file for waited, and slow-but-passing
# checks show up in the results.
wait_wide() {
  local w=0 t=0
  while :; do
    w=$(view_width "$1")
    [ "${w:-0}" -ge "$2" ] && break
    [ $t -ge "$3" ] && break
    sleep 2; t=$((t + 2))
  done
  [ $t -gt "$(cat "$OUT/.waited" 2>/dev/null || echo 0)" ] && echo $t > "$OUT/.waited"
  echo "${w:-0}"
}
# ", after N s" when the checks since the last call had to wait, then starts counting again.
waited() { local t; t=$(cat "$OUT/.waited" 2>/dev/null || echo 0); rm -f "$OUT/.waited"; [ "$t" -gt 0 ] && printf ', after %s s' "$t"; return 0; }
FAIL=0
# First launch asks for the car before anything else.
SEEN=0
for i in $(seq 1 20); do   # slow emulators can take a while to show it
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml"
  grep -q "First, choose your car" "$OUT/ui.xml" && { SEEN=1; break; }
  # Android 10's emulator sometimes never brings the app up from the first start (the launcher
  # is still settling): after 20 s, start it again, once.
  if [ $i = 10 ]; then
    echo "  (first launch: app not on screen after 20 s, starting it again)" >> "$OUT/result.txt"
    adb shell input keyevent KEYCODE_HOME; sleep 2
    timeout 60 adb shell am start -W -n $PKG/.MainActivity > /dev/null 2>&1; sleep 6
  fi
  sleep 2
done
if [ $SEEN = 1 ]; then
  adb exec-out screencap -p > "$OUT/0-choose-car.png"
  log "car picker: shown first"
  # Engine: one tap on the box opens the list of engines for the model and year (Ford, 2010 by default).
  if tap_text "Model" || tap_id modelInput; then
    adb shell input text "Escape"; sleep 1
    adb shell input keyevent KEYCODE_ENTER; sleep 1
    { tap_text "Engine" || tap_id engineInput; } > /dev/null; sleep 2
    adb exec-out screencap -p > "$OUT/0b-engine-list.png"
    # Dumps can fail while the list animates open, so try a few times (clearing the old dump first).
    ENG=0
    for i in 1 2 3 4; do
      adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-engine.xml" 2>/dev/null
      grep -q 'text="2.5 I4"' "$OUT/ui-engine.xml" && { ENG=1; break; }
      # The list is a pop-up window of its own, which the screen dump often leaves out: look for it.
      adb shell dumpsys window windows 2>/dev/null | grep -q "Window{.*PopupWindow" && { ENG=1; break; }
      sleep 1
    done
    [ $ENG = 1 ] && log "engine list: opens on one tap" || { log "engine list: FAILED (no list)"; FAIL=1; }
    tap_contains "First, choose your car" > /dev/null; sleep 1   # closes the list without closing the sheet
    # Put the keyboard away so the buttons under it can be tapped (Back only while it's showing).
    adb shell dumpsys input_method | grep -q "mInputShown=true" && { adb shell input keyevent KEYCODE_BACK; sleep 1; }
  else
    log "engine list: FAILED (no Model box)"; FAIL=1
  fi
  # Something can still be over the button on a slow phone: the engine list, the keyboard, or the
  # sheet scrolled so the button is below the screen. Clear whichever it is, then try again.
  NL=0
  for i in 1 2 3 4 5; do
    tap_text "Not listed" && { NL=1; break; }
    if adb shell dumpsys window windows 2>/dev/null | grep -q "Window{.*PopupWindow"; then tap_contains "First, choose your car" > /dev/null
    elif adb shell dumpsys input_method 2>/dev/null | grep -qE "mInputShown=true|isInputViewShown=true"; then adb shell input keyevent KEYCODE_BACK
    else adb shell input swipe 540 1800 540 1200 300
    fi
    sleep 2
  done
  if [ $NL = 0 ]; then
    adb exec-out screencap -p > "$OUT/0c-car-picker-stuck.png"
    log "car picker: FAILED (no Not listed button)"; FAIL=1
    # Last resort, so the rest of the tour isn't stuck behind the picker: close it with Back.
    adb shell input keyevent KEYCODE_BACK; sleep 2
  fi
  sleep 1
else
  log "car picker: FAILED (not shown on first launch)"; FAIL=1
fi
remember_tabs
shot 1-opened
alive && log "open: OK" || { log "open: FAILED (app not running)"; FAIL=1; }
app_views "$OUT/views-start.txt"
if grep "app:id/recordGroup" "$OUT/views-start.txt" | grep -q "{[0-9a-f]* G"; then log "record drive: hidden until connected"; else log "record drive: FAILED (shown before connecting)"; FAIL=1; fi
# 2.5.35: the Graphs tab's Record drive is always there (greyed out until connected), so it can be found.
if grep "app:id/graphRecordButton" "$OUT/views-start.txt" | grep -q "{[0-9a-f]* V"; then log "record drive: on Graphs before connecting (greyed out)"; else log "record drive: FAILED (not on Graphs before connecting)"; FAIL=1; fi
# The daily update check runs a few seconds after opening. If an older build is being tested
# and GitHub has a newer one, it offers the update: say Later so the tour can carry on.
sleep 6
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-update.xml"
grep -q "is available" "$OUT/ui-update.xml" && tap_text "Later" > /dev/null
for b in "Connect" "Demo car"; do
  check_button "$b"; r=$?
  case $r in 0) log "button '$b': visible";; 1) log "button '$b': FAILED (too small to tap)"; FAIL=1;; *) log "button '$b': FAILED (missing)"; FAIL=1;; esac
done
tap_text "Demo car" && log "demo: started" || { log "demo: FAILED (button not found)"; FAIL=1; }
sleep 8
tap_text "Allow" > /dev/null || true
shot 2-demo-dashboard
# Disconnect grows to the full row as the demo car connects: on a slow phone, measure again if it's mid-change.
W=$(view_width connectButton); for i in 1 2 3; do [ "${W:-0}" -ge 200 ] && break; sleep 3; W=$(view_width connectButton); done
[ "${W:-0}" -ge 200 ] && log "button 'Disconnect': visible (${W}px)" || { log "button 'Disconnect': FAILED (${W:-0}px wide)"; FAIL=1; }
# While connected, Demo car is hidden and Disconnect spans the row (most of the screen's width).
# Android 10 sometimes can't list the app's views for several seconds after connecting ('?', 0px),
# so read both again, up to 30 s, until the view list answers and shows the connected layout.
SW=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | cut -dx -f1)
for i in 1 2 3 4 5 6 7 8 9 10; do
  DV=$(view_flag demoButton)
  if [ "$DV" != "?" ]; then W2=$(view_width connectButton); [ "${W2:-0}" -gt 0 ] && W=$W2; fi
  [ "$DV" = "G" ] && [ "${W:-0}" -ge $(( ${SW:-1080} * 80 / 100 )) ] && break
  sleep 3
done
if [ "$DV" = "G" ] && [ "${W:-0}" -ge $(( ${SW:-1080} * 80 / 100 )) ]; then log "connected: Demo car hidden, Disconnect full width (${W}px of ${SW}px)"; else log "connected: FAILED (Demo car '${DV:-?}', Disconnect ${W:-0}px of ${SW}px)"; FAIL=1; fi
# Turn the phone sideways: the Dashboard switches to two columns, then back to portrait.
adb shell settings put system accelerometer_rotation 0
# A slow phone (Android 10's emulator) can still be laying the screen out several seconds after
# it turns, so each size is measured until it's right or 20 seconds have passed.
adb shell settings put system user_rotation 1
sleep 3
LW=$(wait_wide connectButton 200 20); LR=$(wait_wide rpmRoundel 200 20)
shot 2b-landscape
if alive && [ "${LW:-0}" -ge 200 ] && [ "${LR:-0}" -ge 200 ]; then log "landscape: OK (Disconnect ${LW}px, dial ${LR}px$(waited))"; else log "landscape: FAILED (Disconnect ${LW:-0}px, dial ${LR:-0}px after 20 s)"; FAIL=1; fi
adb shell settings put system user_rotation 0
sleep 3
W=$(wait_wide connectButton 200 20)
shot 2c-portrait-again
alive && [ "${W:-0}" -ge 200 ] && log "back to portrait: OK$(waited)" || { log "back to portrait: FAILED (Disconnect ${W:-0}px after 20 s)"; FAIL=1; }
# Picture-in-picture: going Home while connected floats the readings in a small window, still connected; opening the app again restores it.
# It's off until switched on: first, going Home leaves no floating window.
adb logcat -c; adb shell input keyevent KEYCODE_HOME; sleep 4
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 3
adb logcat -d -s OBD2Pip:I | grep -q "picture-in-picture: on" && { log "picture-in-picture: FAILED (on before it was switched on)"; FAIL=1; } || log "picture-in-picture: off to start with"
# Centre of a view by its id, from the window's view hierarchy (works while animating).
view_center() {
  app_views "$OUT/views.txt"
  python3 - "$1" "$OUT/views.txt" <<'PY'
import re, sys
stack = []
for line in open(sys.argv[2], encoding='utf-8', errors='ignore'):
    m = re.search(r'^(\s*)\S+\{[^}]* (-?\d+),(-?\d+)-(-?\d+),(-?\d+)', line)
    if not m: continue
    depth = len(m.group(1)); x1, y1, x2, y2 = map(int, m.groups()[1:])
    while stack and stack[-1][0] >= depth: stack.pop()
    ox = sum(s[1] for s in stack); oy = sum(s[2] for s in stack)
    stack.append((depth, x1, y1))
    if ('app:id/' + sys.argv[1]) in line:
        print(ox + (x1 + x2) // 2, oy + (y1 + y2) // 2); sys.exit(0)
PY
}
# Scrolls down from where the page is, a little at a time, until a button with this label is on
# screen, then taps it (labels come from the view's text or its spoken description).
# Diagnostics, scrolled to the very top, so tap_scrolled can work down to any row.
diag_top() { tap_tab Diagnostics; sleep 2; for k in 1 2 3 4 5 6 7 8; do adb shell input swipe 540 700 540 2000 120; done; sleep 1; [ -n "${GROUPS_OPEN:-}" ] || open_groups; }
# Diagnostics keeps its settings and checks in sections that start closed. Open every one once
# (the app remembers), so later steps find their rows by scrolling, then go back to the top.
open_groups() {
  GROUPS_OPEN=1; local opened=0
  for i in $(seq 1 30); do
    adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-groups.xml" 2>/dev/null
    local b=$(python3 - "$OUT/ui-groups.xml" <<'PY'
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
for n in re.findall(r'<node [^>]*>', xml):
    d = (re.search(r'content-desc="([^"]*)"', n) or [None, ''])[1]
    if d.endswith(', collapsed'):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
    if [ -n "$b" ]; then adb shell input tap $b; opened=$((opened+1)); sleep 1; continue; fi
    grep -q 'Help and feedback, expanded' "$OUT/ui-groups.xml" && break
    adb shell input swipe 540 1500 540 1000 300; sleep 1
  done
  log "diagnostics sections: opened $opened"
  for k in 1 2 3 4 5 6 7 8 9 10; do adb shell input swipe 540 700 540 2000 120; done; sleep 1
  # Each section lists its rows in alphabetical order (Your car stays first), and Alerts is under Deeper checks. Top section first: find_scrolled only scrolls down.
  if find_scrolled 'Your car · Adapter log · Faster live data · Hide VIN · Protocol · Reconnect automatically' "$OUT/ui-order.xml"; then log "diagnostics sections: Your car first"
  else log "diagnostics sections: FAILED (Your car not first, or Car and connection not in order)"; FAIL=1; fi
  if find_scrolled 'Alerts · Code history · Codes from other modules · Codes recently cleared? · Custom readings' "$OUT/ui-order.xml"; then log "diagnostics sections: in alphabetical order, Alerts under Deeper checks"
  else log "diagnostics sections: FAILED (Deeper checks not in order, or Alerts not in it)"; FAIL=1; fi
  for k in 1 2 3 4 5 6 7 8 9 10; do adb shell input swipe 540 700 540 2000 120; done; sleep 1
}
tap_scrolled() {
  # Up to 30 steps of 500px: Diagnostics is over 10,000px long, with Help at the bottom.
  for i in $(seq 1 30); do tap_text "$1" > /dev/null && return 0; adb shell input swipe 540 1500 540 1000 300; sleep 1; done
  return 1
}
# Scrolls down from wherever the page is until a screen dump matches a pattern; the dump is left in $2.
find_scrolled() {
  # Up to 30 steps of 500px: Diagnostics is over 10,000px long, and App updates is at the bottom.
  for i in $(seq 1 30); do
    adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$2" 2>/dev/null
    grep -q "$1" "$2" && return 0
    adb shell input swipe 540 1500 540 1000 300; sleep 1
  done
  return 1
}
# Record drive sits just below the bottom of the screen on the Dashboard, and the Dashboard
# animates, so screen dumps of it fail. Scroll it up by a known 600px (a slow drag held still
# before letting go, so it doesn't fling) and tap where the view tree puts the button.
# A slow 600px pull down (held still before letting go, so it doesn't fling).
drag_down_600() {
  if adb shell input motionevent DOWN 540 1100 > /dev/null 2>&1; then
    for y in 1200 1300 1400 1500 1600 1700; do adb shell input motionevent MOVE 540 $y; done
    sleep 1; adb shell input motionevent UP 540 1700
  else
    adb shell input swipe 540 1100 540 1700 2000
  fi
  sleep 1
}
drag_up_600() {
  if adb shell input motionevent DOWN 540 1700 > /dev/null 2>&1; then
    for y in 1600 1500 1400 1300 1200 1100; do adb shell input motionevent MOVE 540 $y; done
    sleep 1; adb shell input motionevent UP 540 1100
  else
    adb shell input swipe 540 1700 540 1100 2500
  fi
  sleep 1
}
tap_record() {
  scroll_top
  local XY; XY=$(view_center recordButton); [ -n "$XY" ] || return 1
  set -- $XY
  if [ "$2" -gt 2000 ]; then drag_up_600; adb shell input tap $1 $(( $2 - 580 )); else adb shell input tap $1 $2; fi
}
# Keeps the emulator's GPS position fresh between the end of a fed route and Stop recording. Newer
# Android stops passing on a position that doesn't change, and the app writes no position once it's
# 5s old: it then carries the route on from the demo car's speed (as for a tunnel), so each
# recording would end wherever the car "drove" to before Stop. A real moving car keeps getting fixes.
# Nudges the position by under half a metre each second, so every fix is new.
gps_hold() {   # $1 longitude, $2 latitude
  touch "$OUT/.gps-hold"
  ( n=0; while [ -f "$OUT/.gps-hold" ]; do n=$((n + 1))
      adb emu geo fix "$(awk "BEGIN{printf \"%.6f\", $1 + ($n % 2) * 0.000004}")" "$2" > /dev/null 2>&1; sleep 1
    done ) &
}
gps_release() { rm -f "$OUT/.gps-hold"; sleep 2; }
# Whether a drive is being recorded with its route right now: the app is then an active location
# user (listed before the history part of the location dump; it moves to the history when it stops).
recording_live() { adb shell dumpsys location 2>/dev/null | sed '/Historical/q' | grep -q "$PKG"; }
# Taps Record drive (or Stop recording) and checks it took, tapping once more if it didn't: on a
# slow phone the tap can land while the page is still settling. $1: on or off, what it should be.
record_set() {
  local want=$1
  for i in 1 2; do
    tap_record || return 1
    # Up to 15s: in passing runs the location request shows within a second, so a longer wait
    # means the tap was missed (a second tap while it was recording would stop it again).
    for j in $(seq 1 15); do
      sleep 1
      if recording_live; then [ $want = on ] && return 0; else [ $want = off ] && return 0; fi
    done
    echo "  (record tap didn't take, tapping again)" >> "$OUT/result.txt"
  done
  return 1
}
# Scrolls the page back to the very top, so positions read from the view tree are on screen.
scroll_top() { adb shell input swipe 540 800 540 2000 200; adb shell input swipe 540 800 540 2000 200; sleep 1; }
# Closes the trip summary if one is open. On a small phone with large text its Done button can be
# below the sheet's first screen, so scroll the sheet up to find it.
close_trip() {
  tap_text "Done" > /dev/null && return 0
  grep -q 'text="Your \(last \)\?drive"' "$OUT/ui.xml" || return 0
  for i in 1 2 3 4 5; do adb shell input swipe 540 1800 540 900 300; sleep 1; tap_text "Done" > /dev/null && return 0; done
  return 1
}
# Each style with its own layout, upright and sideways, with the demo car running. The second
# pass is a small phone with large text (360 dp wide, text at 115%), where crowding shows up.
# Debug builds hold the demo car at 188 km/h here, so every style is seen with a three-digit speed
# (the widest a car reports: 255 km/h, 158 mph). Release builds ignore it and drive as usual.
adb shell am start -n $PKG/.HomeActivity --ei demo_speed 188 > /dev/null 2>&1; sleep 2
for PASS in normal small; do
if [ $PASS = small ]; then adb shell wm density 480; adb shell settings put system font_scale 1.15; sleep 3; fi
for STYLE in "Endurance" "Kerb" "Pit lane" "Drift" "Apex" "British racing" "Race telemetry" "Race telemetry day" "Digital cockpit" "Digital cockpit day" "Cyberpunk" "Cyberpunk day" "Retro digital" "Retro digital day" "Rally stage" "Rally stage night" "Hairline" "Hairline day" "Atomic gauges" "Field unit" "Field unit Mk II" "Asphalt"; do
  [ $PASS = normal ] && [ "$STYLE" = "Asphalt" ] && continue
  # The livery colourways share one layout: the small phone checks it once, as Asphalt. The day
  # and night looks (2.5.28) share their layout too: the small phone checks only the first look.
  [ $PASS = small ] && case "$STYLE" in Endurance|Kerb|"Pit lane"|Drift|Apex|"British racing"|*" day"|*" night") continue;; esac
  SLUG=$(echo "$STYLE" | tr ' A-Z' '-a-z'); [ $PASS = small ] && SLUG="small-$SLUG"
  disconnect_app   # disconnect, so the screen is still
  # The drive just ended was in the light Pit lane style: keep its trip summary for the design check.
  if [ $PASS = normal ] && [ "${LAST_SET:-}" = "Pit lane" ]; then
    sleep 2; shot 7p-trip-pitlane
    adb shell input swipe 540 1700 540 900 400; sleep 1; shot 7p-trip-gforce-pitlane
  fi
  close_trip || true   # close the trip summary if that drive was long enough for one
  # 2.5.33: the compass strip stopped, in a dark and a light style: "Phone compass" (or "No heading"
  # if this emulator has no compass), then "No heading" forced (debug builds only).
  if [ $PASS = normal ] && { [ "${LAST_SET:-}" = "Race telemetry" ] || [ "${LAST_SET:-}" = "Digital cockpit day" ]; }; then
    PREV=$(echo "$LAST_SET" | tr ' A-Z' '-a-z')
    scroll_top; sleep 3; shot "5s-$PREV-compass-stopped"
    adb shell am start -n $PKG/.HomeActivity --ez compass_none true > /dev/null 2>&1; sleep 3; scroll_top; shot "5s-$PREV-compass-none"
    adb shell am start -n $PKG/.HomeActivity --ez compass_none false > /dev/null 2>&1; sleep 2
    alive && log "compass stopped: shots taken after $LAST_SET" || { log "compass stopped: FAILED (app stopped)"; FAIL=1; }
  fi
  open_style || { log "style $STYLE: FAILED (no Style button)"; FAIL=1; continue; }
  sleep 1
  list_pick "$STYLE" && LAST_SET="$STYLE" || { log "style $STYLE: FAILED (not picked from the Style list)"; FAIL=1; }
  sleep 4
  connect_demo || { log "style $STYLE: FAILED (no Demo car)"; FAIL=1; continue; }
  adb shell input swipe 540 900 540 1700 300   # back to the top
  sleep 8
  shot "5-$SLUG"
  # 2.5.33: the compass strip under the title (the demo car drives a made-up winding road). Only a
  # view list that was read and lacks the strip (or has it at no size) counts as a failure.
  if [ $PASS = normal ]; then
    if app_views "$OUT/views-compass.txt"; then
      if grep 'app:id/compassStrip}' "$OUT/views-compass.txt" | grep -vq ' 0,0-0,0 '; then log "compass strip: shown on $STYLE"
      else log "compass strip: FAILED (not shown on $STYLE)"; FAIL=1; fi
    else log "compass strip: view list not readable on $STYLE (screenshot only)"; fi
    # Tapping the strip opens its sheet: what it shows, location for GPS, and a way to hide it.
    if [ "$STYLE" = "Race telemetry" ] || [ "$STYLE" = "Hairline day" ]; then
      XY=$(view_center compassStrip)
      if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; shot "5k-$SLUG-compass-sheet"; adb shell input keyevent KEYCODE_BACK; sleep 2
        alive && log "compass sheet: opened on $STYLE" || { log "compass sheet: FAILED (app stopped)"; FAIL=1; }
      else log "compass sheet: strip not found on $STYLE (skipped)"; fi
    fi
  fi
  # Race telemetry: the g-meter stands beside the trace (the demo car's g-force needs no mount).
  if [ $PASS = normal ] && [ "$STYLE" = "Race telemetry" ]; then
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-gmeter.xml"
    if grep -q "G-force: speeding up" "$OUT/ui-gmeter.xml"; then log "g-force: g-meter on Race telemetry"; else log "g-force: FAILED (no g-meter on Race telemetry)"; FAIL=1; fi
    # 2.5.11 design shots: the trace carries on through a style change (the screen is drawn again),
    # the g-meter at a large font size (its legend may wrap), and Diagnostics' outlined rows.
    shot 5t1-telemetry-before-style-switch
    # Other dashboards' moving gauges keep the screen from going idle while connected, so uiautomator
    # often can't read them (or a Style list open over them). So: Style is found by its view id
    # (dumpsys needs no idle screen), and where a list can't be read, Race telemetry's row and its
    # Night colour are tapped where they were when the list was opened from Race telemetry.
    # Since 2.5.34 a new layout opens the list again on its colours; its chosen colour closes it.
    style_list_find() {   # $1 text: prints its centre from a fresh dump; 2 = list not readable
      local i
      for i in 1 2 3 4; do
        adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
        adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null
        grep -q 'text="Layouts"' "$OUT/ui.xml" && break
        sleep 1
      done
      grep -q 'text="Layouts"' "$OUT/ui.xml" || return 2
      python3 - "$1" "$OUT/ui.xml" <<'PY'
import re, sys
want, xml = sys.argv[1].lower(), open(sys.argv[2], encoding='utf-8', errors='ignore').read()
for m in re.finditer(r'<node [^>]*>', xml):
    t = (re.search(r' text="([^"]*)"', m.group(0)) or [None, ''])[1].lower()
    if t == want:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', m.group(0)).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
    }
    list_close() {   # $1 fallback centre of the chosen colour: taps it, or Back if the list can't be read
      local C; C=$(style_list_find "Night"); [ -n "$C" ] || C=$1
      if [ -n "$C" ]; then adb shell input tap $C; else adb shell input keyevent KEYCODE_BACK; fi
    }
    SW=0; BACK_XY=""; NIGHT_XY=""; GONE=0
    scroll_top; XY=$(view_center themeButton)
    if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2
      BACK_XY=$(style_list_find "Race telemetry"); NIGHT_XY=$(style_list_find "Night")
      for i in 1 2 3 4 5 6; do
        C=$(style_list_find "Digital cockpit"); [ -n "$C" ] && break
        adb shell input swipe 540 1800 540 700 300; sleep 1; SW=$((SW+1))
      done
      [ -n "$C" ] && { adb shell input tap $C; GONE=1; }
    fi
    sleep 6
    if [ $GONE = 1 ]; then
      list_close ""; sleep 3
      scroll_top; XY=$(view_center themeButton)
      if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2
        C=$(style_list_find "Race telemetry"); [ -n "$C" ] || C=$BACK_XY
        [ -n "$C" ] && { adb shell input tap $C; sleep 6; list_close "$NIGHT_XY"; }
      fi
      sleep 5
    else log "trace through style change: FAILED (Digital cockpit not picked)"; FAIL=1; fi
    scroll_top; shot 5t2-telemetry-after-style-switch
    for i in 1 2 3; do
      adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-gmeter-back.xml" 2>/dev/null
      grep -q "G-force: speeding up" "$OUT/ui-gmeter-back.xml" && break; sleep 2
    done
    if ! alive; then log "trace through style change: FAILED (app stopped)"; FAIL=1
    elif grep -q "G-force: speeding up" "$OUT/ui-gmeter-back.xml"; then log "trace through style change: back on Race telemetry, shots taken"
    # uiautomator often can't read a screen just drawn again; the view list (dumpsys) can: the
    # g-meter only has a size when Race telemetry is showing.
    elif app_views "$OUT/views-back.txt" && grep 'app:id/teleGMeter}' "$OUT/views-back.txt" | grep -vq ' 0,0-0,0 '; then
      log "trace through style change: back on Race telemetry (view list), shots taken"
    else log "trace through style change: FAILED (not back on Race telemetry)"; FAIL=1; fi
    adb shell settings put system font_scale 1.3; sleep 5; scroll_top; shot 5t3-telemetry-large-font
    adb shell settings put system font_scale 1.0; sleep 5
    diag_top; sleep 1; shot 5t4-telemetry-diagnostics
    adb shell input swipe 540 1500 540 800 300; sleep 1; shot 5t5-telemetry-diagnostics-rows
    # 2.5.33: "Save routes of recorded drives" in Car and connection, and the section's summary line.
    diag_top; sleep 1
    if find_scrolled "Save routes of recorded drives" "$OUT/ui-route.xml"; then shot 5t6-telemetry-route-setting; log "route setting: shown in Car and connection"
    else log "route setting: FAILED (row not found)"; FAIL=1; fi
    tap_tab Dashboard; sleep 2; scroll_top; sleep 3
  fi
  # The light day looks of the glass and neon layouts: their Graphs and Diagnostics tabs too (2.5.28).
  if [ $PASS = normal ] && { [ "$STYLE" = "Digital cockpit day" ] || [ "$STYLE" = "Cyberpunk day" ]; }; then
    tap_tab Graphs; sleep 4; shot "5g-$SLUG-graphs"
    diag_top; sleep 1; shot "5d-$SLUG-diagnostics"
    tap_tab Dashboard; sleep 2; scroll_top; sleep 3
  fi
  # 2.5.30: Record drive under Saved drives on Graphs, in the light Pit lane style.
  if [ $PASS = normal ] && [ "$STYLE" = "Pit lane" ]; then
    tap_tab Graphs; sleep 3; view_center_bottom graphRecordButton pageGraphs > /dev/null; shot "5g-$SLUG-graphs-record"
    scroll_top; tap_tab Dashboard; sleep 2; scroll_top; sleep 3
  fi
  # Digital cockpit: a sheet must be solid (it was see-through glass before 2.5.11).
  if [ $PASS = normal ] && [ "$STYLE" = "Digital cockpit" ]; then
    if open_style; then sleep 2; shot 5c1-cockpit-sheet; adb shell input keyevent KEYCODE_BACK; sleep 2
    else log "cockpit sheet: FAILED (no Style button)"; FAIL=1; fi
  fi
  # 2.5.34: the Style list (layouts with pictures, the chosen one's colours under it), in a dark
  # livery, a light livery and a light own-layout look, at the top and scrolled to the end.
  if [ $PASS = normal ] && { [ "$STYLE" = "Endurance" ] || [ "$STYLE" = "Pit lane" ] || [ "$STYLE" = "Hairline day" ]; }; then
    if open_style; then sleep 2; shot "5l-$SLUG-style-list"
      adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-style-list-$SLUG.xml" 2>/dev/null
      if grep -q 'text="Layouts"' "$OUT/ui-style-list-$SLUG.xml"; then log "style list: shown on $STYLE"
      else log "style list: not read on $STYLE (screenshot only)"; fi
      adb shell input swipe 540 1800 540 500 300; sleep 1; adb shell input swipe 540 1800 540 500 300; sleep 2; shot "5l-$SLUG-style-list-end"
      adb shell input keyevent KEYCODE_BACK; sleep 2
    else log "style list: FAILED (no Style button on $STYLE)"; FAIL=1; fi
  fi
  # 2.5.34: the new layouts with a reading over its warning level (the engine hot) and one the car
  # doesn't report (fuel level: read when the demo car connects). Debug builds only.
  if [ $PASS = normal ] && case "$STYLE" in "Atomic gauges"|"Field unit"|"Field unit Mk II") true;; *) false;; esac \
     && adb shell run-as $PKG true 2>/dev/null; then
    disconnect_app
    adb shell am start -n $PKG/.HomeActivity --ez demo_hot true --ez demo_no_fuel true > /dev/null 2>&1; sleep 2
    if connect_demo; then
      sleep 14; scroll_top; sleep 2; shot "5h-$SLUG-high-na"; log "high and N/A: shot on $STYLE"
    else log "high and N/A: FAILED (no Demo car on $STYLE)"; FAIL=1; fi
    disconnect_app
    adb shell am start -n $PKG/.HomeActivity --ez demo_hot false --ez demo_no_fuel false > /dev/null 2>&1; sleep 2
    connect_demo; sleep 8
  fi
  adb shell settings put system user_rotation 1; sleep 5
  shot "6-$SLUG-landscape"
  alive && log "style $STYLE: upright and sideways OK" || { log "style $STYLE: FAILED (app stopped)"; FAIL=1; }
  adb shell settings put system user_rotation 0; sleep 4
  # Digital cockpit: after Disconnect, Connect must be drawn at full brightness again (it once
  # kept the faded look of the pressed or outline style until the app was reopened).
  if [ $PASS = normal ] && [ "$STYLE" = "Digital cockpit" ]; then
    disconnect_app
    close_trip || true; sleep 2
    scroll_top; XY=$(view_center connectButton); shot "6b-$SLUG-after-disconnect"
    # Left of centre, clear of the "Connect" label.
    set -- $XY; PX=$(( ${1:-400} - 220 )); PY=${2:-0}
    LUM=$(python3 - "$OUT/6b-$SLUG-after-disconnect.png" $PX $PY <<'PY'
import sys, zlib, struct
# A small PNG reader (no extra packages): returns the brightest channel at x, y.
path, x, y = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
data = open(path, 'rb').read(); pos = 8; idat = b''; w = h = 0; ctype = 6
while pos < len(data):
    n, kind = struct.unpack('>I4s', data[pos:pos + 8]); body = data[pos + 8:pos + 8 + n]; pos += 12 + n
    if kind == b'IHDR': w, h, depth, ctype = struct.unpack('>IIBB', body[:10])
    elif kind == b'IDAT': idat += body
bpp = 4 if ctype == 6 else 3; raw = zlib.decompress(idat); stride = w * bpp; prev = bytearray(stride); row = None
for r in range(y + 1):
    f = raw[r * (stride + 1)]; line = bytearray(raw[r * (stride + 1) + 1:(r + 1) * (stride + 1)])
    for i in range(stride):
        a = line[i - bpp] if i >= bpp else 0; b = prev[i]; c = prev[i - bpp] if i >= bpp else 0
        if f == 1: line[i] = (line[i] + a) & 255
        elif f == 2: line[i] = (line[i] + b) & 255
        elif f == 3: line[i] = (line[i] + (a + b) // 2) & 255
        elif f == 4:
            p = a + b - c; pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
            line[i] = (line[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
    prev = line
print(max(prev[x * bpp:x * bpp + 3]))
PY
)
    if [ "${LUM:-0}" -ge 120 ]; then log "cockpit Connect after disconnect: bright ($LUM)"; else log "cockpit Connect after disconnect: FAILED (faded, $LUM)"; FAIL=1; fi
    connect_demo   # carry on connected, as the next style expects
  fi
done
done
adb shell wm density reset; adb shell settings put system font_scale 1.0; sleep 3
# The crash report window, for the design check, in the light Pit lane and the dark Asphalt style.
# Debug builds make a sample report when asked (crash_report_demo), and the window shows when the
# app opens afresh. Release builds (the install test) ignore the request, so it's only checked here.
crash_window() {   # $1 style
  local slug; slug=$(echo "$1" | tr ' A-Z' '-a-z')
  app_front; disconnect_app; close_trip || true
  if open_style; then sleep 1; list_pick "$1"; sleep 3; fi
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --ez crash_report_demo true > /dev/null 2>&1
  local i; for i in 1 2 3 4; do
    sleep 3; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null
    grep -q "closed unexpectedly" "$OUT/ui.xml" && break
  done
  shot "11c-crash-window-$slug"; cp "$OUT/ui.xml" "$OUT/ui-crash-$slug.xml" 2>/dev/null
  if grep -q "closed unexpectedly" "$OUT/ui.xml"; then log "crash report window ($1): shown"; tap_text "No thanks"; sleep 2
  else log "crash report window ($1): FAILED (not shown)"; FAIL=1; adb shell input keyevent KEYCODE_BACK; fi
}
if adb shell dumpsys package $PKG 2>/dev/null | grep -m1 "pkgFlags=" | grep -q DEBUGGABLE; then
  crash_window "Pit lane"; crash_window "Asphalt"
  connect_demo || log "connected after crash window: FAILED (no Demo car)"
fi
# Unconfirmed readings in Enhanced diagnostics, for the design check: debug builds can be given a
# car without the car sheet (demo_car). A 2018 Forester gets the unconfirmed engine readings, and
# the demo answers its CVT temperature (confirmed) and its oil temperature and knock (unconfirmed).
enhanced_unconfirmed() {   # $1 style
  local slug; slug=$(echo "$1" | tr ' A-Z' '-a-z')
  app_front; disconnect_app; close_trip || true
  if open_style; then sleep 1; list_pick "$1"; sleep 3; fi
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --es demo_car Subaru,2018,Forester > /dev/null 2>&1; sleep 4
  connect_demo || { log "enhanced unconfirmed ($1): FAILED (no Demo car)"; FAIL=1; return; }
  local ok=0
  diag_top
  adb logcat -c
  if tap_scrolled "Enhanced diagnostics"; then
    for i in $(seq 1 15); do
      adb logcat -d -s OBD2Deep:I > "$OUT/deep-unconfirmed-$slug.txt" 2>/dev/null
      grep -Eq "enhanced: .*Engine oil temperature=90 °C.*Knock correction=" "$OUT/deep-unconfirmed-$slug.txt" && { ok=1; break; }; sleep 2
    done
    sleep 2; shot "13-enhanced-unconfirmed-$slug"
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-unconfirmed-$slug.xml" 2>/dev/null
    adb shell input swipe 540 1800 540 900 300; sleep 1; shot "13-enhanced-unconfirmed-$slug-2"
    adb shell input keyevent KEYCODE_BACK; sleep 2
  fi
  if [ $ok = 1 ] && grep -q "unconfirmed" "$OUT/ui-unconfirmed-$slug.xml"; then log "enhanced unconfirmed ($1): shown"
  else log "enhanced unconfirmed ($1): FAILED ($(tail -1 "$OUT/deep-unconfirmed-$slug.txt" 2>/dev/null | cut -c1-120))"; FAIL=1; fi
}
# Subaru's transmission (CVT) fluid temperature, "Gearbox temp", as a graph and a Dashboard readout (2.5.35): with the Subaru demo
# car still chosen, add its graph, then put it in Readout 2; the demo answers it (70 °C warming to 85).
# Both are put back afterwards, so the rest of the tour sees the usual graphs and readouts.
# Opens Graphs → Add a graph (All, from the top of the page), taps each reading named after $1 to add
# or remove its graph, takes shot $1 (if not empty) and closes the sheet. Returns 2 if the sheet didn't
# open, 1 if a reading wasn't found. Call it disconnected: while connected the graphs' live lines keep
# the screen busy and screen dumps (so every tap by text) fail.
graph_sheet() {   # $1 shot name or "", then the readings
  local name="$1"; shift
  tap_tab Graphs; sleep 3
  # Graphs keeps its scroll position, often at the bottom (Record drive): fling all the way to the top,
  # since tap_scrolled only scrolls down.
  for k in 1 2 3 4 5 6; do adb shell input swipe 540 600 540 2000 150; done; sleep 1
  tap_exact "All" > /dev/null; sleep 1
  tap_scrolled "+ Add a graph" || return 2
  sleep 2
  local missed=0 r i got
  for r in "$@"; do
    got=0
    for i in 1 2 3 4 5 6 7 8 9; do
      adb shell rm -f /sdcard/ui.xml
      tap_text "$r" > /dev/null && { got=1; break; }
      # An empty screen dump (a slow phone still drawing the sheet) is no reason to scroll past it: try again.
      [ -s "$OUT/ui.xml" ] || { sleep 2; continue; }
      adb shell input swipe 540 1600 540 1100 300; sleep 1
    done
    [ $got = 1 ] || { missed=1; echo "  ($r not found in Add a graph)" >> "$OUT/result.txt"; }
  done
  [ -n "$name" ] && shot "$name"
  adb shell input keyevent KEYCODE_BACK; sleep 1
  return $missed
}
# The top of the Graphs page, after a fling (it keeps its scroll position).
graphs_top() { tap_tab Graphs; sleep 2; for k in 1 2 3 4 5 6; do adb shell input swipe 540 600 540 2000 150; done; sleep 1; }
# Lower-case, dashes for spaces and commas: "Jeep,2020,Wrangler" -> "jeep-wrangler" (with cut).
slug_of() { echo "$1" | tr ' ,' '--' | tr 'A-Z' 'a-z'; }
subaru_cvt_live() {   # $1 style
  local slug; slug=$(slug_of "$1")
  local ok=1
  app_front; tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
  # Add the graph while disconnected (with Oil temp, so the two temperatures people graph together
  # are seen side by side), then connect and check the app read it.
  graph_sheet "17a-cvt-add-graph-$slug" "Oil temp" "Gearbox temp"; local g=$?
  if [ $g != 2 ]; then
    [ $g = 0 ] || { ok=0; echo "  (subaru cvt: not in Add a graph)" >> "$OUT/result.txt"; }
    tap_tab Dashboard; sleep 1; adb logcat -c
    connect_demo || { ok=0; echo "  (subaru cvt: no Demo car)" >> "$OUT/result.txt"; }
    graphs_top
    local found=0
    for i in $(seq 1 15); do
      adb logcat -d -s OBD2Live:I > "$OUT/live-cvt-$slug.txt" 2>/dev/null
      grep -q "maker reading SCVT answered at 7E1 2210D2" "$OUT/live-cvt-$slug.txt" && { found=1; break; }; sleep 2
    done
    # Gearbox temp is the fifth graph (after RPM, Speed, Throttle body and Oil temp): bring it on screen.
    sleep 4; drag_up_600; drag_up_600; drag_up_600; shot "17b-cvt-graph-$slug"
    [ $found = 1 ] || { ok=0; echo "  (subaru cvt: graph added, but no answer logged)" >> "$OUT/result.txt"; }
    # Take the graphs off again.
    tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
    graph_sheet "" "Oil temp" "Gearbox temp" || true
  else ok=0; shot "17x-cvt-no-add-graph-$slug"; echo "  (subaru cvt: Add a graph not opened)" >> "$OUT/result.txt"; fi
  graphs_top; tap_exact "All" > /dev/null
  tap_tab Dashboard; sleep 1
  connect_demo || { ok=0; echo "  (subaru cvt: no Demo car for the readout)" >> "$OUT/result.txt"; }
  diag_top
  if tap_scrolled "Dashboard readouts" && tap_contains "Readout 2"; then
    local got=0
    for i in $(seq 1 16); do tap_text "Gearbox temp" > /dev/null && { got=1; break; }; adb shell input swipe 540 2000 540 600 300; sleep 1; done
    if [ $got = 1 ] && tap_text "Save"; then
      sleep 4; tap_tab Dashboard; sleep 8; scroll_top
      shot "17c-cvt-readout-$slug"
      shot_360dp "cvt-readout-$slug"
      adb shell run-as $PKG cat shared_prefs/obd_reader.xml 2>/dev/null | grep -q 'dash_slots">[^<]*SCVT' || { ok=0; echo "  (subaru cvt: readout not saved)" >> "$OUT/result.txt"; }
      diag_top
      tap_scrolled "Dashboard readouts" && tap_contains "Readout 2" && tap_text "Fuel level" && tap_text "Save" && sleep 4
    else ok=0; echo "  (subaru cvt: not in the readout picker)" >> "$OUT/result.txt"; adb shell input keyevent KEYCODE_BACK; sleep 1; fi
  else ok=0; echo "  (subaru cvt: readout picker not opened)" >> "$OUT/result.txt"; fi
  alive || ok=0
  if [ $ok = 1 ]; then log "subaru cvt temp ($1): graphed and in a readout"; else log "subaru cvt temp ($1): FAILED"; FAIL=1; fi
}
# Gearbox temp on other makes (2.5.36): with a demo car of that make chosen, add the Gearbox temp graph
# and check the app found it under that make's own request (the demo answers 70 °C warming to 85).
gearbox_live_make() {   # $1 demo car (make,year,model)  $2 the address and request it must answer at
  local slug; slug=$(slug_of "$(echo "$1" | cut -d, -f1,3)")
  local ok=1
  app_front; tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --es demo_car "$1" > /dev/null 2>&1; sleep 4
  graph_sheet "" "Gearbox temp"; local g=$?
  if [ $g = 0 ]; then
    tap_tab Dashboard; sleep 1; adb logcat -c
    connect_demo || { log "gearbox temp ($1): FAILED (no Demo car)"; FAIL=1; return; }
    graphs_top
    local found=0
    for i in $(seq 1 15); do
      adb logcat -d -s OBD2Live:I > "$OUT/live-gearbox-$slug.txt" 2>/dev/null
      grep -q "maker reading SCVT answered at $2" "$OUT/live-gearbox-$slug.txt" && { found=1; break; }; sleep 2
    done
    # Gearbox temp is the fourth graph (after RPM, Speed and Throttle body): bring it on screen.
    sleep 4; drag_up_600; drag_up_600; shot "17f-gearbox-graph-$slug"
    [ $found = 1 ] || { ok=0; echo "  (gearbox temp $1: no answer at $2 logged)" >> "$OUT/result.txt"; }
    tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
    graph_sheet "" "Gearbox temp" || true
  elif [ $g = 1 ]; then ok=0; echo "  (gearbox temp $1: not in Add a graph)" >> "$OUT/result.txt"
  else ok=0; echo "  (gearbox temp $1: Add a graph not opened)" >> "$OUT/result.txt"; fi
  graphs_top; tap_exact "All" > /dev/null
  tap_tab Dashboard; sleep 1; connect_demo > /dev/null || true
  alive || ok=0
  if [ $ok = 1 ]; then log "gearbox temp ($1): answered at $2"; else log "gearbox temp ($1): FAILED"; FAIL=1; fi
}
# A make whose gearbox number is unconfirmed (DS, tried on Peugeot's request): Add a graph and the
# readout picker mark Gearbox temp "unconfirmed" on a second line (design gate, 2.5.36).
gearbox_unconfirmed() {   # $1 demo car (make,year,model)
  local slug; slug=$(slug_of "$(echo "$1" | cut -d, -f1,3)")
  local ok=1
  app_front; tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --es demo_car "$1" > /dev/null 2>&1; sleep 4
  # Disconnected, so the screen is still and screen dumps work.
  graphs_top
  tap_exact "All" > /dev/null; sleep 1
  if tap_scrolled "+ Add a graph"; then
    sleep 2
    if find_scrolled 'text="unconfirmed"' "$OUT/ui-gearbox-unconfirmed.xml"; then shot "17g-gearbox-unconfirmed-add-graph-$slug"
    else ok=0; shot "17g-gearbox-unconfirmed-add-graph-$slug"; echo "  (gearbox unconfirmed $1: no marking in Add a graph)" >> "$OUT/result.txt"; fi
    adb shell input keyevent KEYCODE_BACK; sleep 1
  else ok=0; echo "  (gearbox unconfirmed $1: Add a graph not opened)" >> "$OUT/result.txt"; fi
  graphs_top; tap_exact "All" > /dev/null
  diag_top
  if tap_scrolled "Dashboard readouts" && tap_contains "Readout 2"; then
    sleep 1
    if find_scrolled 'unconfirmed' "$OUT/ui-gearbox-unconfirmed-readout.xml"; then shot "17h-gearbox-unconfirmed-readout-$slug"
    else ok=0; shot "17h-gearbox-unconfirmed-readout-$slug"; echo "  (gearbox unconfirmed $1: no marking in the readout picker)" >> "$OUT/result.txt"; fi
    # Close both sheets without saving.
    adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
  else ok=0; echo "  (gearbox unconfirmed $1: readout picker not opened)" >> "$OUT/result.txt"; fi
  # Connected again, as the steps after expect.
  tap_tab Dashboard; sleep 1; connect_demo > /dev/null || true
  alive || ok=0
  if [ $ok = 1 ]; then log "gearbox temp unconfirmed ($1): marked in Add a graph and the readout picker"; else log "gearbox temp unconfirmed ($1): FAILED"; FAIL=1; fi
}
# Record drive on the Graphs tab in the 2.5.34 styles (George, 2.5.35: it went missing there):
# connected to the demo car, it must show under Saved drives.
graph_record_style() {   # $1 style
  local slug; slug=$(echo "$1" | tr ' A-Z' '-a-z')
  app_front; tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
  if open_style; then sleep 1; list_pick "$1"; sleep 3; else log "graphs record drive ($1): FAILED (style not picked)"; FAIL=1; return; fi
  # Not connected yet: the button is there, greyed out.
  tap_tab Graphs; sleep 3
  view_center_bottom graphRecordButton pageGraphs > /dev/null
  shot "17e-graphs-record-off-$slug"
  [ "$(view_flag graphRecordButton)" = V ] || { log "graphs record drive ($1): FAILED (not shown before connecting)"; FAIL=1; }
  scroll_top; tap_tab Dashboard; sleep 1
  connect_demo || { log "graphs record drive ($1): FAILED (no Demo car)"; FAIL=1; return; }
  tap_tab Graphs; sleep 4
  local XY; XY=$(view_center_bottom graphRecordButton pageGraphs)
  shot "17d-graphs-record-$slug"
  local flag; flag=$(view_flag graphRecordButton)
  if [ -n "$XY" ] && [ "$flag" = V ]; then log "graphs record drive ($1): shown"
  else log "graphs record drive ($1): FAILED (flag $flag, at ${XY:-nowhere})"; FAIL=1; fi
  app_views "$OUT/views-graphs-$slug.txt"
  scroll_top; tap_tab Dashboard; sleep 1
}
# The top bar on a 360dp-wide phone, where the app name, time and the car and style buttons are
# tightest, for the design check: the name and the time should be the same size and both whole.
shot_360dp() {   # $1 style slug
  local W; W=$(adb shell wm size | grep -o '[0-9]*x' | head -1 | tr -d x)
  [ -n "$W" ] || return 0
  adb shell wm density $((W * 160 / 360)); sleep 5; tap_tab Dashboard > /dev/null; sleep 1; scroll_top; shot "14e-360dp-$1"
  adb shell wm density reset; sleep 5; tap_tab Dashboard > /dev/null; sleep 1; scroll_top
}
# The same in a style with a narrow heading font (Race telemetry's is condensed), with two cars set.
top_bar_360dp() {   # $1 style
  local slug; slug=$(echo "$1" | tr ' A-Z' '-a-z')
  app_front; disconnect_app; close_trip || true
  if open_style; then sleep 1; list_pick "$1"; sleep 3; fi
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity > /dev/null 2>&1; sleep 4
  shot_360dp "$slug"
}
# Your cars (the car switcher), for the design check: debug builds are given two cars without the
# car sheet (demo_car, and demo_car_add to start a second car first). Then the car button's list,
# a switch to the other car, and Add a car closed without saving, which must leave both cars as they were.
car_switcher() {   # $1 style, $2 "add" to also try Add a car
  local slug; slug=$(echo "$1" | tr ' A-Z' '-a-z')
  app_front; disconnect_app; close_trip || true
  if open_style; then sleep 1; list_pick "$1"; sleep 3; fi
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --es demo_car Subaru,2018,Forester --ez demo_cars_clear true > /dev/null 2>&1; sleep 4
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --es demo_car Mazda,2006,Tribute --ez demo_car_add true > /dev/null 2>&1; sleep 4
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity > /dev/null 2>&1; sleep 4
  tap_tab Dashboard > /dev/null; sleep 1; scroll_top; shot "14a-car-button-$slug"
  if [ "${2:-}" = add ]; then shot_360dp "$slug"; fi
  local ok=0
  if tap_id carSwitchButton; then
    sleep 2; shot "14b-your-cars-$slug"
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-cars-$slug.xml" 2>/dev/null
    if grep -q "2006 Mazda Tribute" "$OUT/ui-cars-$slug.xml" && grep -q "2018 Subaru Forester" "$OUT/ui-cars-$slug.xml" && tap_contains "2018 Subaru Forester"; then
      sleep 5; tap_tab Dashboard > /dev/null; sleep 1; scroll_top; shot "14c-switched-$slug"
      adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-switched-$slug.xml" 2>/dev/null
      grep -q "Chosen: 2018 Subaru Forester" "$OUT/ui-switched-$slug.xml" && ok=1
    fi
  fi
  if [ $ok = 1 ] && [ "${2:-}" = add ]; then
    ok=0
    if tap_id carSwitchButton && sleep 2 && tap_text "Add a car"; then
      sleep 2; shot "14d-add-car-$slug"
      # Back closes the car sheet without saving (a second Back only if the first just hid the keyboard).
      adb shell input keyevent KEYCODE_BACK; sleep 2
      tap_id carSwitchButton || { adb shell input keyevent KEYCODE_BACK; sleep 2; tap_id carSwitchButton; } && {
        sleep 2; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-cars-after-add-$slug.xml" 2>/dev/null
        grep -q "2006 Mazda Tribute" "$OUT/ui-cars-after-add-$slug.xml" && grep -q "2018 Subaru Forester" "$OUT/ui-cars-after-add-$slug.xml" \
          && ! grep -q "Car not chosen yet" "$OUT/ui-cars-after-add-$slug.xml" && ok=1
        adb shell input keyevent KEYCODE_BACK; sleep 1
      }
    fi
  fi
  if [ $ok = 1 ]; then log "car switcher ($1): OK"; else log "car switcher ($1): FAILED"; FAIL=1; fi
}
# Drive history by car, for the design check: debug builds are given sample drives in the two cars
# (demo_drives) and one from before cars were saved. Drive history opens on the chosen car (the
# Subaru) with a row of cars at the top; All cars names each drive's car. The history is put back after.
drives_by_car() {   # $1 style
  local slug; slug=$(echo "$1" | tr ' A-Z' '-a-z')
  app_front; disconnect_app; close_trip || true
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --ez demo_drives true > /dev/null 2>&1; sleep 4
  app_front; tap_tab Dashboard > /dev/null; sleep 1; scroll_top
  local ok=0 XY try i
  for try in 1 2 3; do
    # A slow phone can leave the home screen in front after the restart: bring the app back first.
    app_front; tap_tab Dashboard > /dev/null; sleep 1
    XY=$(view_center_bottom historyButton pageDashboard)
    [ -n "$XY" ] || { scroll_top; continue; }
    adb shell input tap $XY; sleep 2
    for i in 1 2 3; do
      adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-drives-car-$slug.xml" 2>/dev/null
      grep -q 'text="All cars"' "$OUT/ui-drives-car-$slug.xml" && grep -q 'text="Mazda Tribute"' "$OUT/ui-drives-car-$slug.xml" \
        && grep -q 'text="2 drives · ' "$OUT/ui-drives-car-$slug.xml" && { ok=1; break; }; sleep 2
    done
    if [ $ok = 1 ]; then shot "14f-drives-one-car-$slug"; break; fi
    shot "14f-drives-try$try-$slug"
    echo "  (drive history by car, try $try: $(adb shell dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity' | tr -s ' '))" >> "$OUT/result.txt"
    # Close the sheet only if it opened; a Back with no sheet would leave the app.
    grep -q 'text="Drive history"' "$OUT/ui-drives-car-$slug.xml" 2>/dev/null && { adb shell input keyevent KEYCODE_BACK; sleep 1; }
    scroll_top
  done
  if [ $ok = 1 ]; then
    ok=0
    if tap_text "All cars"; then
      sleep 2; shot "14g-drives-all-cars-$slug"
      adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-drives-all-$slug.xml" 2>/dev/null
      grep -q 'text="4 drives · ' "$OUT/ui-drives-all-$slug.xml" && grep -q 'text="2006 Mazda Tribute"' "$OUT/ui-drives-all-$slug.xml" && ok=1
    fi
  fi
  # A car with fewer drives: the sheet keeps its height, so the row of cars stays where it was.
  if [ $ok = 1 ] && tap_text "Mazda Tribute"; then
    sleep 2; shot "14h-drives-fewer-$slug"
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-drives-fewer-$slug.xml" 2>/dev/null
    local before after
    before=$(grep -o 'text="All cars"[^>]*bounds="[^"]*"' "$OUT/ui-drives-all-$slug.xml" | grep -o 'bounds="[^"]*"')
    after=$(grep -o 'text="All cars"[^>]*bounds="[^"]*"' "$OUT/ui-drives-fewer-$slug.xml" | grep -o 'bounds="[^"]*"')
    if grep -q 'text="1 drive · ' "$OUT/ui-drives-fewer-$slug.xml" && [ -n "$before" ] && [ "$before" = "$after" ]; then :
    else ok=0; echo "  (drive history by car: row of cars moved from $before to $after, or the car's drive wasn't listed)" >> "$OUT/result.txt"; fi
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 1
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --ez demo_drives_clear true > /dev/null 2>&1; sleep 4
  if [ $ok = 1 ]; then log "drive history by car ($1): OK"; else log "drive history by car ($1): FAILED"; FAIL=1; fi
}
if adb shell dumpsys package $PKG 2>/dev/null | grep -m1 "pkgFlags=" | grep -q DEBUGGABLE; then
  enhanced_unconfirmed "Pit lane"; subaru_cvt_live "Pit lane"; enhanced_unconfirmed "Asphalt"; subaru_cvt_live "Asphalt"
  gearbox_live_make "Jeep,2020,Wrangler" "7E1 2204FE"; gearbox_live_make "Toyota,2020,Camry" "701 221627"
  gearbox_unconfirmed "DS,2020,DS7"
  car_switcher "Pit lane"; drives_by_car "Pit lane"; top_bar_360dp "Race telemetry"; car_switcher "Asphalt" add; drives_by_car "Asphalt"
  graph_record_style "Pit lane"; graph_record_style "Atomic gauges"; graph_record_style "Field unit"; graph_record_style "Field unit Mk II"
  # Asphalt again, as the rest of the tour expects.
  app_front; tap_tab Dashboard; sleep 1; disconnect_app; close_trip || true
  if open_style; then sleep 1; list_pick "Asphalt"; sleep 3; fi
  # Back to no car chosen, as the rest of the tour expects.
  app_front; disconnect_app; close_trip || true
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity --es demo_car none --ez demo_cars_clear true > /dev/null 2>&1; sleep 4
  # Diagnostics lays out its sections before that extra clears the car, so Car and connection
  # (open while no car is chosen) started closed: open the app once more with no car chosen.
  adb shell am force-stop $PKG; sleep 2
  timeout 60 adb shell am start -W -n $PKG/.HomeActivity > /dev/null 2>&1; sleep 4
  connect_demo || log "connected after unconfirmed readings: FAILED (no Demo car)"
fi
adb shell am start -n $PKG/.HomeActivity --ei demo_speed 0 > /dev/null 2>&1; sleep 2   # back to normal driving
# A longer drive, then Disconnect: the trip summary should sum it up.
sleep 35
disconnect_app
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-trip.xml"
shot 7-trip-summary
if grep -q "Your drive" "$OUT/ui-trip.xml" && grep -q "Top speed" "$OUT/ui-trip.xml"; then log "trip summary: shown"; else log "trip summary: FAILED (not shown)"; FAIL=1; fi
# G-force: the drive's hardest braking, speeding up and cornering, under the scores.
adb shell input swipe 540 1700 540 900 400; sleep 1
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-trip-g.xml"
shot 7b-trip-gforce
if grep -q "Cornering" "$OUT/ui-trip-g.xml" && grep -q "Speeding up" "$OUT/ui-trip-g.xml"; then log "g-force: trip summary shows peaks"; else log "g-force: FAILED (no peaks in trip summary)"; FAIL=1; fi
# Share the drive as a picture: the image is made and Android's share sheet opens.
if tap_text "Share as a picture" && tap_contains "Story (9:16)"; then
  # The preview is in the same window, with Story and Square to switch between; Share sends the card.
  sleep 3
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-preview.xml"
  shot 8b-share-preview
  if grep -q 'content-desc="Preview"' "$OUT/ui-preview.xml" && grep -qi 'text="Share"' "$OUT/ui-preview.xml"; then log "share preview: shown"; else log "share preview: FAILED (not shown)"; FAIL=1; fi
  # Tap and hold the preview: it grows into a full-screen layer, and goes when the finger lifts.
  PXY=$(python3 - "$OUT/ui-preview.xml" <<'PY'
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
m = re.search(r'content-desc="Preview"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if m: x1, y1, x2, y2 = map(int, m.groups()); print((x1 + x2) // 2, (y1 + y2) // 2)
PY
)
  if [ -n "$PXY" ]; then
    set -- $PXY
    adb shell input swipe $1 $2 $1 $2 3000 &
    HOLD=$!
    sleep 2
    shot 8c-share-preview-held
    PEEK=$(adb shell dumpsys window windows 2>/dev/null | grep -c "Window{.*PopupWindow")
    wait $HOLD; sleep 1
    AFTER=$(adb shell dumpsys window windows 2>/dev/null | grep -c "Window{.*PopupWindow")
    if [ "${PEEK:-0}" -ge 1 ] && [ "${AFTER:-0}" -lt "${PEEK:-0}" ]; then log "share preview: enlarges on hold"; else log "share preview: FAILED (hold: ${PEEK:-0} layers, after: ${AFTER:-0})"; FAIL=1; fi
  else
    log "share preview: FAILED (preview not found to hold)"; FAIL=1
  fi
  tap_text "Share" > /dev/null || true
  sleep 3
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-share.xml"
  # The picture can still be being written when the share sheet opens: give it up to 10 seconds.
  CARD=""; for i in 1 2 3 4 5; do CARD=$(pull_made story.png Pictures "$OUT/9-drive-card.png"); [ -n "$CARD" ] && break; sleep 2; done
  if [ -n "$CARD" ]; then
    log "drive card: made"
  elif [ "$API" -lt 29 ] && grep -qi 'resolver\|chooser' "$OUT/ui-share.xml"; then
    # Android 8 and 9 release builds: the picture is only shared, not saved, so the share sheet opening is the check.
    log "drive card: made (share sheet open)"
  else
    log "drive card: FAILED (no picture)"; FAIL=1
  fi
  shot 9a-share-sheet
  adb shell input keyevent KEYCODE_BACK; sleep 2
else
  log "drive card: FAILED (button missing)"; FAIL=1
fi
tap_text "Done" > /dev/null || true
connect_demo
sleep 8
# Performance timers: the sheet opens and follows the demo car (staging, ready, timing).
tap_tab Dashboard > /dev/null; sleep 2; scroll_top
XY=$(view_center_bottom perfButton pageDashboard); [ -n "$XY" ] && adb shell input tap $XY
sleep 25
shot 10-performance
app_views "$OUT/views-perf.txt"
# The screen keeps animating, so a UI dump can fail; try a few times.
for i in 1 2 3 4 5 6; do
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-perf.xml"
  grep -q "Performance timers" "$OUT/ui-perf.xml" && break; sleep 2
done
# Older Android can't dump an animating screen, so also count the app's windows: a sheet adds one.
WINS=$(adb shell dumpsys window windows 2>/dev/null | grep -c "Window #.*$PKG")
if grep -q "Performance timers" "$OUT/ui-perf.xml" || grep -q "Performance timers" "$OUT/views-perf.txt" || [ "${WINS:-0}" -ge 2 ]; then log "performance timers: shown"; else log "performance timers: FAILED (not shown)"; FAIL=1; fi
adb shell input keyevent KEYCODE_BACK; sleep 2
# Codes are now also read on their own shortly after connecting, so they may already be listed.
# Drive history: the drive summed up earlier is listed (Dashboard, under the score), in km or in miles
# (the tour has picked mph by now, and Drive history follows it).
tap_tab Dashboard > /dev/null; sleep 2; scroll_top
HIST=0
for try in 1 2; do
  XY=$(view_center_bottom historyButton pageDashboard)
  [ -n "$XY" ] || { scroll_top; continue; }
  adb shell input tap $XY; sleep 2
  for i in 1 2 3 4 5; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-history.xml"
    grep -q 'text="Drive history"' "$OUT/ui-history.xml" && grep -qE " (km|mi) · " "$OUT/ui-history.xml" && { HIST=1; break; }; sleep 2
  done
  shot 4a-drive-history
  adb shell input keyevent KEYCODE_BACK; sleep 1
  [ $HIST = 1 ] && break
  [ $try = 1 ] && echo "  (drive history: not read on the first try, trying again)" >> "$OUT/result.txt"
  app_front; tap_tab Dashboard > /dev/null; sleep 2; scroll_top
done
[ $HIST = 1 ] && log "drive history: listed" || { log "drive history: FAILED (not shown)"; FAIL=1; }
scroll_top
tap_tab Diagnostics && { tap_text "Read codes" || grep -q "P0133" "$OUT/ui.xml"; } && sleep 3 && shot 4-diagnostics && log "diagnostics: OK" || { log "diagnostics: FAILED"; FAIL=1; }
# Freeze frame: the demo car stored one with P0133; it's shown on that code's card.
FF=0
for i in 1 2 3 4 5; do
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-freeze.xml"
  grep -q "freeze frame" "$OUT/ui-freeze.xml" && grep -q "Long-term fuel trim" "$OUT/ui-freeze.xml" && { FF=1; break; }
  adb shell input swipe 540 1600 540 900 300; sleep 1
done
shot 4c-freeze-frame
[ $FF = 1 ] && log "freeze frame: shown with P0133" || { log "freeze frame: FAILED (not shown)"; FAIL=1; }
# Battery check: the demo car starts with the engine off and cranks, so a check is measured.
BC=0
for i in 1 2 3 4 5 6; do
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-battery.xml"
  grep -q "Lowest while starting" "$OUT/ui-battery.xml" && { BC=1; break; }
  adb shell input swipe 540 1600 540 900 300; sleep 1
done
shot 4d-battery-check
[ $BC = 1 ] && log "battery check: $(grep -o 'Lowest while starting [0-9.]* V' "$OUT/ui-battery.xml" | head -1)" || { log "battery check: FAILED (not measured)"; FAIL=1; }
scroll_top
# Code report: saved straight to Downloads › OBD2 Reader (the other choice is Share).
SAVED=0
# Screen dumps sometimes fail on a busy emulator, so the whole step gets a second go.
for attempt in 1 2; do
  diag_top; tap_scrolled "Save or share code report" > /dev/null
  sleep 1
  for k in 1 2 3; do tap_text "Save to phone (Downloads)" > /dev/null && break; sleep 1; done
  sleep 2; adb logcat -d -s OBD2Save:I 2>/dev/null | grep -q "saved .* to Downloads" && SAVED=1
  adb shell ls "/sdcard/Download/OBD2 Reader/" 2>/dev/null | grep -q "." && SAVED=1
  [ $SAVED = 1 ] && break
  shot "4e-code-report-try$attempt"; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-report-$attempt.xml"
  # A choice left open would hide everything after it: close it, start from the top.
  adb shell input keyevent KEYCODE_BACK; sleep 1; tap_tab Diagnostics > /dev/null; sleep 1; scroll_top
done
tap_tab Diagnostics > /dev/null; sleep 1
[ $SAVED = 1 ] && log "code report: saved to Downloads" || { log "code report: FAILED (not saved)"; FAIL=1; }
# VIN from the plate: typed in, it's shown instead of the car's, with what the car reports.
if tap_scrolled "Not your VIN? Enter it"; then
  sleep 1; adb shell input keyevent KEYCODE_MOVE_END $(for i in $(seq 1 20); do printf 'KEYCODE_DEL '; done)
  adb shell input text LFASAMPLX00000001; sleep 1
  tap_text "Save" > /dev/null; sleep 2
  # The note sits under the VIN card, which can be at the bottom of the screen: bring it up first.
  adb shell input swipe 540 1500 540 900 400; sleep 1
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-vin.xml"
  shot 4b-vin-entered
  if grep -q "engine computer reports" "$OUT/ui-vin.xml" && grep -q "Change the VIN you entered" "$OUT/ui-vin.xml"; then
    log "VIN from the plate: shown, with the car's own"
  else
    log "VIN from the plate: FAILED (not shown)"; FAIL=1
  fi
  tap_text "Change the VIN you entered" > /dev/null && sleep 1 && tap_text "Use the car's VIN" > /dev/null; sleep 1
else
  log "VIN from the plate: FAILED (no button)"; FAIL=1
fi
# VIN details: a made-up 2021 Ford Explorer VIN (valid check digit) is looked up in the vPIC data
# inside the app, shows its details, and offers the car choice filled in from it (not saved).
# $1 names the style for the screenshots: the Vehicle block with its links, the sheet, and the
# filled-in car choice. (Run in Asphalt; after the replay step the VIN dialog didn't take the
# typed VIN reliably, so it isn't repeated in Pit lane.)
# Hide VIN is on (the default): a tap on the VIN card shows the whole VIN, another tap hides it again.
vin_reveal() {
  if ! tap_text "Hidden (Hide VIN is on)"; then log "VIN tap to show ($1): FAILED (no hidden VIN on the card)"; FAIL=1; return 1; fi
  sleep 1; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-vin-shown-$1.xml"
  shot "4b2s-vin-shown-$1"
  if grep -q 'text="1FMVK8HB0MLH8DPVJ"' "$OUT/ui-vin-shown-$1.xml" && grep -q "tap to hide" "$OUT/ui-vin-shown-$1.xml"; then
    log "VIN tap to show ($1): whole VIN shown"
  else
    log "VIN tap to show ($1): FAILED (VIN still hidden after a tap)"; FAIL=1; return 1
  fi
  tap_text "1FMVK8HB0MLH8DPVJ" > /dev/null
  sleep 1; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-vin-hidden-$1.xml"
  if grep -q 'text="Hidden (Hide VIN is on)"' "$OUT/ui-vin-hidden-$1.xml" && grep -q "tap to show" "$OUT/ui-vin-hidden-$1.xml"; then
    log "VIN tap to show ($1): hidden again by a second tap"
  else
    log "VIN tap to show ($1): FAILED (second tap didn't hide it)"; FAIL=1
  fi
}
vin_details() {
  # From the top of Diagnostics: the page may have been left scrolled past the Vehicle block.
  diag_top; adb logcat -c
  if ! tap_scrolled "Not your VIN? Enter it" && ! tap_scrolled "Change the VIN you entered"; then log "VIN details ($1): FAILED (no enter button)"; FAIL=1; return 1; fi
  sleep 1; adb shell input keyevent KEYCODE_MOVE_END $(for i in $(seq 1 20); do printf 'KEYCODE_DEL '; done)
  adb shell input text 1FMVK8HB0MLH8DPVJ; sleep 1
  tap_text "Save" > /dev/null; sleep 2
  adb shell input swipe 540 1500 540 900 400; sleep 1
  # Reading the data takes a moment on a slow phone.
  for i in $(seq 1 15); do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-vin-title-$1.xml"
    grep -q "VIN details" "$OUT/ui-vin-title-$1.xml" && break; sleep 2
  done
  shot "4b2-vin-vehicle-$1"
  vin_reveal "$1"
  if grep -q "2021 Ford Explorer Platinum" "$OUT/ui-vin-title-$1.xml" && tap_text "VIN details"; then
    sleep 2; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-vin-details-$1.xml"
    shot "4b3-vin-details-$1"
    if grep -q "Model: Explorer" "$OUT/ui-vin-details-$1.xml" && grep -q "Built in: Wayne, Michigan, United States" "$OUT/ui-vin-details-$1.xml"; then
      log "VIN details ($1): shown from the data in the app"
    else
      log "VIN details ($1): FAILED (sheet missing details)"; FAIL=1
    fi
    if tap_scrolled "Use this for my car"; then
      # The same tap scrolled the sheet to its button: open it again scrolled down for that screenshot.
      sleep 2; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-vin-car-$1.xml"
      shot "4b5-vin-car-filled-$1"
      if grep -q "Filled in from your VIN" "$OUT/ui-vin-car-$1.xml" && grep -q 'text="Explorer"' "$OUT/ui-vin-car-$1.xml"; then
        log "VIN details ($1): car choice filled in"
      else
        log "VIN details ($1): FAILED (car choice not filled in)"; FAIL=1
      fi
      # Closed without saving: the chosen car stays as it was.
      adb shell input keyevent KEYCODE_BACK; sleep 1
    else
      log "VIN details ($1): FAILED (no Use this for my car)"; FAIL=1
      adb shell input keyevent KEYCODE_BACK; sleep 1
    fi
  else
    log "VIN details ($1): FAILED (no title or VIN details button)"; FAIL=1
  fi
  # What the app said about reading the data (never the VIN itself).
  adb logcat -d -s OBD2Vin:* 2>/dev/null | grep -o "VIN details.*" | tail -3 | while read -r l; do log "  app: $l"; done
  tap_scrolled "Change the VIN you entered" > /dev/null && sleep 1 && tap_text "Use the car's VIN" > /dev/null; sleep 1
}
vin_details asphalt
# Record and replay: a saved recording replays like the demo car. Debug builds: a sample (made
# from the demo car, VIN hidden) goes into the app's own folder first; release builds can't be
# written to that way, so only the sheet is checked.
SAMPLE="$(dirname "$0")/sample-recording.txt"
DEBUG_BUILD=0; adb shell run-as $PKG true 2>/dev/null && DEBUG_BUILD=1
if [ $DEBUG_BUILD = 1 ] && [ -f "$SAMPLE" ]; then
  adb push "$SAMPLE" /data/local/tmp/sample-recording.txt > /dev/null 2>&1
  adb shell chmod 644 /data/local/tmp/sample-recording.txt
  adb shell "run-as $PKG sh -c 'mkdir -p files/replies && cp /data/local/tmp/sample-recording.txt files/replies/recording-20261113-104200.txt'"
fi
# Disconnect is on the Dashboard (this step starts on Diagnostics), and replay only starts with nothing connected.
tap_tab Dashboard; sleep 2
disconnect_app > /dev/null || log "record and replay: demo car didn't disconnect first"
# Disconnecting sums up the drive: close that first.
tap_text "Done" > /dev/null 2>&1; sleep 1
adb logcat -c
# Opens the Record and replay sheet from Diagnostics. Returns 1 if the row isn't there.
open_replies() {
  diag_top
  if ! find_scrolled 'text="Record and replay"' "$OUT/ui-replies.xml"; then
    # Its section (Car and connection) can have closed again, if the app started up with a car
    # chosen: open any closed section once more, then look again.
    cp "$OUT/ui-replies.xml" "$OUT/ui-replies-missing.xml" 2>/dev/null
    GROUPS_OPEN=; diag_top
    find_scrolled 'text="Record and replay"' "$OUT/ui-replies.xml" || return 1
    log "record and replay: its section had closed, opened it again"
  fi
  tap_text "Record and replay" > /dev/null; sleep 2
}
# Picks a style from the Dashboard's Style list (it closes when one is tapped).
pick_style() {
  tap_tab Dashboard; sleep 2; scroll_top
  open_style > /dev/null || return 1
  sleep 1
  list_pick "$1"
  sleep 4
}
# Both sheets, in one style: the list, then one recording (title "Recording", its buttons stacked).
replies_sheets() {
  open_replies || { log "record and replay ($1): FAILED (row missing)"; FAIL=1; return 1; }
  adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-replies-$1.xml"
  shot "4c-record-replay-$1"
  if grep -q "Record car replies" "$OUT/ui-replies-$1.xml" && grep -q "Open a recording file" "$OUT/ui-replies-$1.xml"; then log "record and replay ($1): sheet shown"
  else log "record and replay ($1): FAILED (sheet not shown)"; FAIL=1; fi
  if [ $DEBUG_BUILD = 1 ]; then
    # The row shows the recording's size, not a word to tap: tap it by its car name.
    if grep -q "Demo car (sample recording)" "$OUT/ui-replies-$1.xml" && grep -q 'text="[0-9,]* KB"' "$OUT/ui-replies-$1.xml" && tap_contains "Demo car (sample recording)"; then
      sleep 2
      adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-recording-$1.xml"
      shot "4d-recording-$1"
      if grep -q 'text="Recording"' "$OUT/ui-recording-$1.xml" && grep -q 'text="Replay"' "$OUT/ui-recording-$1.xml" && grep -q 'text="Save or share"' "$OUT/ui-recording-$1.xml" && grep -q 'text="Delete"' "$OUT/ui-recording-$1.xml"; then
        log "record and replay ($1): recording sheet shown"
      else log "record and replay ($1): FAILED (recording sheet not shown)"; FAIL=1; fi
      # Delete asks first; Cancel keeps the recording.
      if [ "$1" = asphalt ]; then
        if tap_text "Delete" && sleep 1 && adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb shell cat /sdcard/ui.xml > "$OUT/ui-delete.xml" && grep -q "Delete this recording?" "$OUT/ui-delete.xml"; then
          shot 4e-delete-asks
          tap_text "Cancel" > /dev/null; sleep 1
          log "record and replay: Delete asks first"
        else log "record and replay: FAILED (Delete didn't ask first)"; FAIL=1; fi
      fi
      adb shell input keyevent KEYCODE_BACK; sleep 1
    else log "record and replay ($1): FAILED (sample recording not listed with its size)"; FAIL=1; fi
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 1
}
# The Graphs tab's Engine and Fuel lists and the "Add a graph" sheet, top and bottom, for the design check (screenshots only).
graph_lists() {
  tap_tab Graphs; sleep 3; scroll_top
  tap_text "Engine" > /dev/null && { sleep 2; shot "3d-graphs-engine-$1"; }
  tap_text "Fuel" > /dev/null && { sleep 2; adb shell input swipe 540 1800 540 900 300; sleep 1; shot "3e-graphs-fuel-$1"; }
  scroll_top
  if tap_text "All" > /dev/null && sleep 1 && tap_scrolled "+ Add a graph"; then
    sleep 2; shot "3f-add-graph-top-$1"
    for i in 1 2 3 4 5 6 7 8 9 10 11 12; do adb shell input swipe 540 1800 540 700 300; done; sleep 1
    shot "3g-add-graph-bottom-$1"
    adb shell input keyevent KEYCODE_BACK; sleep 1
    log "graph lists ($1): shown"
  else log "graph lists ($1): add sheet not opened (screenshots only)"; fi
  scroll_top; tap_text "All" > /dev/null; sleep 1
}
# Asphalt (a dark style) is showing after the style tour; Pit lane is a light one.
replies_sheets asphalt
graph_lists asphalt
if pick_style "Pit lane"; then replies_sheets pit-lane
  graph_lists pit-lane
  # The EV battery sheet in the light style too, for the design check (the demo car is petrol: N/A).
  # A tap can land while the list is still settling from the scroll, so check the sheet ran and try twice.
  EVP=0
  for attempt in 1 2; do
    diag_top; adb logcat -c
    if tap_scrolled "EV battery"; then
      for i in 1 2 3 4 5 6 7 8; do adb logcat -d -s OBD2Deep:I | grep -q "ev battery:" && { EVP=1; break; }; sleep 2; done
      if [ $EVP = 1 ]; then sleep 2; shot 13-ev-battery-pit-lane; adb shell input keyevent KEYCODE_BACK; sleep 2; break; fi
    fi
  done
  [ $EVP = 1 ] && log "ev battery (pit-lane): sheet shown" || log "ev battery (pit-lane): not shown (screenshot only, not a failure)"
  pick_style "Asphalt" || { log "record and replay: FAILED (Asphalt not picked again)"; FAIL=1; }
else log "record and replay: FAILED (couldn't pick Pit lane)"; FAIL=1; fi
# 2.5.11 design shots: raised buttons (Read codes, Record drive) go under the status-bar strip when
# scrolled, not over the clock.
diag_top; sleep 1; adb shell input swipe 540 1500 540 800 300; sleep 1; shot 5a1-asphalt-diagnostics-rows
tap_tab Dashboard; sleep 2; scroll_top; adb shell input swipe 540 1700 540 600 300; sleep 1; shot 5a2-asphalt-dashboard-scrolled
scroll_top; sleep 1
if [ $DEBUG_BUILD = 1 ]; then
  adb logcat -c
  if open_replies && tap_contains "Demo car (sample recording)" && sleep 2 && tap_text "Replay"; then
    sleep 10
    if adb logcat -d -s OBD2Replay:I | grep -q "Replaying a recording" && [ "$(view_flag demoButton)" = G ]; then log "record and replay: sample recording replayed"
    else log "record and replay: FAILED (replay didn't connect)"; FAIL=1; fi
    shot 4f-replaying
    disconnect_app > /dev/null
  else log "record and replay: FAILED (sample recording not opened)"; FAIL=1; fi
else
  log "record and replay: replay not checked (release build)"
fi
connect_demo > /dev/null || { log "record and replay: FAILED (demo car didn't reconnect)"; FAIL=1; }
# App updates: the row is on Diagnostics, near the bottom. Tapping it asks GitHub for the latest release.
# Start from the top and scroll in small steps, so a fling can't carry the row past the screen.
diag_top
if find_scrolled 'text="App updates"' "$OUT/ui-updates.xml"; then
  # The button sits under the row's text: scroll a little more until it's on screen, then tap it.
  for i in 1 2 3; do tap_text "Check for updates" > /dev/null && break; adb shell input swipe 540 1500 540 1100 300; sleep 1; done
  sleep 8
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-updates2.xml"
  shot 11-updates
  grep -q "is available" "$OUT/ui-updates2.xml" && tap_text "Later" > /dev/null
  CHECK=$(adb logcat -d -s OBD2Updater:I 2>/dev/null | grep -o "latest build [0-9]*, installed [0-9]*\|check failed.*" | tail -1)
  # A failed check because the emulator's network dropped for a moment (no DNS, timeout, no route)
  # is not the app's fault: wait for the network and ask again, twice, before calling it a failure.
  for i in 1 2; do
    case "$CHECK" in "check failed"*resolve*|"check failed"*timeout*|"check failed"*"timed out"*|"check failed"*Network*|"check failed"*connect*) ;; *) break ;; esac
    echo "  (updates: $CHECK; network hiccup, asking again)" >> "$OUT/result.txt"
    for t in 1 2 3 4 5 6; do adb shell ping -c 1 -W 3 github.com > /dev/null 2>&1 && break; sleep 5; done
    adb logcat -c
    for j in 1 2 3; do tap_text "Check for updates" > /dev/null && break; adb shell input swipe 540 1500 540 1100 300; sleep 1; done
    sleep 8
    grep -q "is available" "$OUT/ui-updates2.xml" && tap_text "Later" > /dev/null
    CHECK=$(adb logcat -d -s OBD2Updater:I 2>/dev/null | grep -o "latest build [0-9]*, installed [0-9]*\|check failed.*" | tail -1)
  done
  case "$CHECK" in
    "latest build"*) log "updates: GitHub checked ($CHECK)" ;;
    *) log "updates: FAILED (${CHECK:-no check logged})"; FAIL=1 ;;
  esac
  # The rest of the row: what's changed since this version, from the changelog on GitHub.
  tap_text "App updates" > /dev/null; sleep 6
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-changes.xml"
  if grep -q "Couldn&apos;t load the changelog\|Couldn't load the changelog" "$OUT/ui-changes.xml"; then
    echo "  (updates: changelog didn't load, trying once more)" >> "$OUT/result.txt"
    adb shell input keyevent KEYCODE_BACK; sleep 10
    tap_text "App updates" > /dev/null; sleep 8
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-changes.xml"
  fi
  shot 11b-whats-new
  if grep -q "What&apos;s new since\|What's new since" "$OUT/ui-changes.xml" && ! grep -q "Couldn&apos;t load the changelog\|Couldn't load the changelog" "$OUT/ui-changes.xml"; then log "updates: changes since this version shown"; else log "updates: FAILED (changelog not shown)"; FAIL=1; fi
  adb shell input keyevent KEYCODE_BACK; sleep 1
else
  log "updates: FAILED (row missing)"; FAIL=1
fi
tap_tab Graphs && sleep 4 && shot 3-graphs && log "graphs: OK" || { log "graphs: FAILED"; FAIL=1; }
# Graph order: move Speed above RPM (paused, so the screen can be read), then put it back.
scroll_top; XY=$(view_center graphPause); [ -n "$XY" ] && adb shell input tap $XY; sleep 1
adb logcat -c
XY=$(view_center graphOrder); [ -n "$XY" ] && adb shell input tap $XY; sleep 2
if tap_text "Move Speed up" > /dev/null; then
  sleep 1; shot 3b-graph-order; tap_text "Done" > /dev/null; sleep 1
  ORDER=$(adb logcat -d -s OBD2Graphs:I 2>/dev/null | grep -o "order: [0-9A-Z,]*" | tail -1)
  case "$ORDER" in "order: 0D,0C"*) log "graph order: changed ($ORDER)" ;; *) log "graph order: FAILED (${ORDER:-no change})"; FAIL=1 ;; esac
  XY=$(view_center graphOrder); [ -n "$XY" ] && adb shell input tap $XY; sleep 2
  tap_text "Move Speed down" > /dev/null; tap_text "Done" > /dev/null; sleep 1
else
  log "graph order: FAILED (couldn't open it)"; FAIL=1
fi
# Or tap and hold a graph and drag it: RPM dragged below Speed.
scroll_top; adb logcat -c
app_views "$OUT/views-graphs.txt"
STRIPS=$(python3 - "$OUT/views-graphs.txt" <<'PY'
import re, sys
stack = []; out = []
for line in open(sys.argv[1], encoding='utf-8', errors='ignore'):
    m = re.search(r'^(\s*)(\S+)\{[^}]* (-?\d+),(-?\d+)-(-?\d+),(-?\d+)', line)
    if not m: continue
    depth = len(m.group(1)); x1, y1, x2, y2 = map(int, m.groups()[2:])
    while stack and stack[-1][0] >= depth: stack.pop()
    ox = sum(s[1] for s in stack); oy = sum(s[2] for s in stack)
    stack.append((depth, x1, y1))
    if 'GraphStripView' in m.group(2): out.append(f"{ox + (x1 + x2) // 2} {oy + (y1 + y2) // 2}")
print(" ".join(out[:2]))
PY
)
set -- $STRIPS
if [ -n "$4" ] && adb shell input motionevent DOWN $1 $2 > /dev/null 2>&1; then
  sleep 1.5
  STEP=$(( ($4 - $2 + 200) / 8 ))
  for k in 1 2 3 4 5 6 7 8; do adb shell input motionevent MOVE $1 $(( $2 + k * STEP )); done
  sleep 1; adb shell input motionevent UP $1 $(( $2 + 8 * STEP )); sleep 2
  shot 3c-graph-dragged
  ORDER=$(adb logcat -d -s OBD2Graphs:I 2>/dev/null | grep -o "order: [0-9A-Z,]*" | tail -1)
  case "$ORDER" in "order: 0D,0C"*) log "graph order: dragged ($ORDER)" ;; *) log "graph order: FAILED (drag: ${ORDER:-no change})"; FAIL=1 ;; esac
  XY=$(view_center graphOrder); [ -n "$XY" ] && adb shell input tap $XY; sleep 2
  tap_text "Move Speed down" > /dev/null; tap_text "Done" > /dev/null; sleep 1
else
  log "graph order: drag not checked (no touch events on this emulator)"
fi
XY=$(view_center graphPause); [ -n "$XY" ] && adb shell input tap $XY; sleep 1
# 2.5.30: Record drive on the Graphs tab too, under Saved drives, while connected.
XY=$(view_center_bottom graphRecordButton pageGraphs)
shot 3d-graphs-record
if [ -n "$XY" ] && [ "$(view_flag graphRecordButton)" = V ]; then log "record drive: on Graphs under Saved drives while connected"; else log "record drive: FAILED (not on Graphs while connected)"; FAIL=1; fi
scroll_top
# Video overlay: record a short drive on the Dashboard (Record drive shows once connected), then make an overlay video from it.
tap_tab Dashboard; sleep 2; scroll_top
# Route: allow location up front (so the "save the route?" question is skipped) and feed the
# emulator a moving GPS position while it records; the recording should then say "with route".
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION 2>/dev/null
adb shell pm grant $PKG android.permission.ACCESS_COARSE_LOCATION 2>/dev/null
adb shell settings put secure location_mode 3 2>/dev/null
adb emu geo fix 151.2093 -33.8688 > /dev/null 2>&1
# 2.5.33: location alone no longer saves routes (the compass strip can use it too), so "Save routes
# of recorded drives" is switched on first, in Diagnostics → Car and connection.
diag_top; sleep 1
if tap_scrolled "Save routes of recorded drives"; then sleep 2
  adb logcat -d -s OBD2Route:I | grep -q "save routes: on" && log "route setting: switched on" || { log "route setting: FAILED (not switched on)"; FAIL=1; }
else log "route setting: FAILED (row not found)"; FAIL=1; fi
tap_tab Dashboard; sleep 2; scroll_top
# Hold the start while Record is tapped, so the recording's first position is the start itself
# (newer Android passes on no position until it changes, and the app would estimate the start).
gps_hold 151.2093 -33.8688
record_set on && log "record drive: on the Dashboard while connected" || { log "record drive: FAILED (no button on the Dashboard)"; FAIL=1; }
gps_release
ROUTE=0
for i in $(seq 1 10); do
  adb emu geo fix "$(awk "BEGIN{print 151.2093 + $i * 0.0004}")" "$(awk "BEGIN{print -33.8688 - $i * 0.0003}")" > /dev/null 2>&1
  sleep 2
done
# The Graphs tab animates, so screen dumps often fail: try a few, and also ask Android whether
# the app is getting GPS updates right now (release builds can't be read with run-as afterwards).
for i in 1 2 3 4; do
  adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-recording.xml" 2>/dev/null
  grep -q "with route" "$OUT/ui-recording.xml" && { ROUTE=1; break; }; sleep 1
done
adb shell dumpsys location > "$OUT/location.txt" 2>/dev/null
[ $ROUTE = 0 ] && grep -iE "gps|fused" "$OUT/location.txt" | grep -q "$PKG" && ROUTE=1
# Minimised, the route must keep recording (positions further south, so they can be told apart).
adb logcat -c; adb shell input keyevent KEYCODE_HOME; sleep 2
for i in $(seq 1 12); do
  adb emu geo fix "$(awk "BEGIN{print 151.2140 + $i * 0.0004}")" "$(awk "BEGIN{print -33.8800 - $i * 0.0003}")" > /dev/null 2>&1
  sleep 2
done
gps_hold 151.2188 -33.8836   # where the fed route ends, until Stop recording
adb shell dumpsys location > "$OUT/location-background.txt" 2>/dev/null
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 5
shot 8a0-back-from-minimised
# 2.5.30: while recording, the Graphs tab's Record drive is a red Stop recording button.
tap_tab Graphs; sleep 2; view_center_bottom graphRecordButton pageGraphs > /dev/null; shot 3e-graphs-recording
scroll_top; tap_tab Dashboard; sleep 2
adb logcat -d -s OBD2Close:I OBD2Pip:I AndroidRuntime:E > "$OUT/record-close.txt" 2>/dev/null
scroll_top; echo "record $(view_center recordButton) connect $(view_center connectButton) demo $(view_flag demoButton)" > "$OUT/record-stop.txt"
record_set off; gps_release; sleep 1
shot 8a-recorded
# Debug builds: check the file itself has positions.
F=$(adb shell run-as $PKG ls files/logs 2>/dev/null | tr -d '\r' | grep csv | tail -1)
if [ -n "$F" ]; then
  adb exec-out run-as $PKG cat "files/logs/$F" > "$OUT/recorded.csv"
  head -1 "$OUT/recorded.csv" | grep -q "Latitude" && awk -F, 'NR>1 && $(NF-2) != "" {n++} END {exit !(n > 0)}' "$OUT/recorded.csv" && ROUTE=1
fi
[ $ROUTE = 1 ] && log "route: saved with the recording" || { log "route: FAILED (not saved)"; FAIL=1; }
if [ -s "$OUT/recorded.csv" ]; then
  BG=$(awk -F, 'NR>1 && $(NF-2) != "" && $(NF-2)+0 < -33.8790 {n++} END {print n+0}' "$OUT/recorded.csv")
  [ "$BG" -ge 5 ] && log "route while minimised: kept ($BG rows)" || { log "route while minimised: FAILED (only $BG rows with a position)"; FAIL=1; }
fi
tap_tab Dashboard; disconnect_app
# The drive card for this drive should draw the route that was just recorded.
adb logcat -c
if tap_text "Share as a picture"; then
  sleep 3; shot 8a2-card-with-route
  PTS=$(adb logcat -d -s OBD2Share:I 2>/dev/null | grep -o "route of [0-9]* points" | grep -o "[0-9]*" | tail -1)
  [ "${PTS:-0}" -ge 2 ] && log "drive card: route outline ($PTS points)" || { log "drive card: FAILED (no route outline, ${PTS:-0} points)"; FAIL=1; }
  tap_text "Cancel" > /dev/null || adb shell input keyevent KEYCODE_BACK; sleep 1
else
  log "drive card: FAILED (no trip summary after the recorded drive)"; FAIL=1
fi
tap_text "Done" > /dev/null || true
# The same route again: record a second drive over the same positions; its summary compares it with last time.
tap_tab Dashboard; sleep 2; scroll_top
connect_demo; sleep 2
adb emu geo fix 151.2093 -33.8688 > /dev/null 2>&1
adb logcat -c
gps_hold 151.2093 -33.8688
if record_set on; then
  gps_release
  for i in $(seq 1 10); do adb emu geo fix "$(awk "BEGIN{print 151.2093 + $i * 0.0004}")" "$(awk "BEGIN{print -33.8688 - $i * 0.0003}")" > /dev/null 2>&1; sleep 2; done
  # The fed route skips about 1 km here (the first drive spends that time minimised). Give it the
  # time a car would need, or the app rightly takes the skip for a GPS error and leaves part out.
  sleep 20
  for i in $(seq 1 12); do adb emu geo fix "$(awk "BEGIN{print 151.2140 + $i * 0.0004}")" "$(awk "BEGIN{print -33.8800 - $i * 0.0003}")" > /dev/null 2>&1; sleep 2; done
  gps_hold 151.2188 -33.8836
  # What GPS the second recording got, to compare with the first's if the routes don't match.
  adb shell dumpsys location > "$OUT/location-second.txt" 2>/dev/null
  # Give the app a moment to finish saving the recording: the comparison reads the saved file.
  record_set off; gps_release; sleep 2
  tap_tab Dashboard; disconnect_app; sleep 3
  shot 8a3-same-route
  adb logcat -d -s OBD2Route:I > "$OUT/same-route.txt" 2>/dev/null
  if grep -q "same route as the drive" "$OUT/same-route.txt"; then log "same route: compared with last time ($(grep -o 'Time [^,]*' "$OUT/same-route.txt" | tail -1))"; else
    log "same route: FAILED (not compared: $(tail -1 "$OUT/same-route.txt" | cut -c1-100))"; FAIL=1
    # Debug builds: keep both recordings, to see why their routes didn't match.
    for f in $(adb shell run-as $PKG ls files/logs 2>/dev/null | tr -d '\r' | grep csv); do adb exec-out run-as $PKG cat "files/logs/$f" > "$OUT/route-$f"; done
  fi
  # Each drive's route outline is kept beside it, so the next summary needn't read the recordings again.
  # (Debug builds only: a release build's files can't be listed.)
  if adb shell run-as $PKG true > /dev/null 2>&1; then
    OUTLINES=$(adb shell run-as $PKG ls files/logs 2>/dev/null | tr -d '\r' | grep -c '\.outline$')
    if [ "${OUTLINES:-0}" -ge 2 ]; then log "route outlines: kept beside the drives ($OUTLINES)"; else log "route outlines: FAILED (${OUTLINES:-0} kept)"; FAIL=1; fi
  fi
  for k in 1 2 3; do adb shell input swipe 540 1800 540 700 300; done; sleep 1; shot 8a4-same-route-lines
  tap_text "Done" > /dev/null || adb shell input keyevent KEYCODE_BACK; sleep 1
else
  gps_release
  log "same route: FAILED (couldn't record a second drive)"; FAIL=1
fi
tap_tab Graphs; sleep 2
XY=$(view_center_bottom savedLogsButton pageGraphs)
# The page is scrolled to the bottom now, so its chips and text sit under the status bar. The strip
# behind the status bar must hide them: between the clock and the icons, the strip is one plain colour.
shot 8a5-status-bar-scrolled
adb exec-out screencap > "$OUT/scrim.raw" 2>/dev/null
SB=$(grep -o "[0-9]*,[0-9]*-[0-9]*,[0-9]* #[0-9a-f]* app:id/statusScrim" "$OUT/views.txt" | head -1 | sed 's/^[0-9]*,[0-9]*-[0-9]*,\([0-9]*\) .*/\1/')
SCRIM=$(python3 - "$OUT/scrim.raw" "${SB:-0}" <<'PY'
import struct, sys
raw = open(sys.argv[1], 'rb').read(); top = int(sys.argv[2])
if len(raw) < 16 or top < 24: print('unknown'); sys.exit()
w, h = struct.unpack('<II', raw[:8]); head = len(raw) - w * h * 4
if head not in (12, 16): print('unknown'); sys.exit()
px = lambda x, y: raw[head + (y * w + x) * 4: head + (y * w + x) * 4 + 3]
ref = px(w // 2, top - 6); worst = 0
for y in range(4, top - 4, 2):
    for x in range(int(w * 0.40), int(w * 0.70), 4):
        worst = max(worst, sum(abs(a - b) for a, b in zip(px(x, y), ref)))
print('plain' if worst <= 30 else 'covered-by-page')
PY
)
case "$SCRIM" in
  plain) log "status bar strip: page text hidden behind it";;
  unknown) log "status bar strip: not checked (screen capture or strip size not found)";;
  *) log "status bar strip: FAILED (page text shows under the clock)"; FAIL=1;;
esac
[ -n "$XY" ] && adb shell input tap $XY; sleep 2
shot 8b-saved-drives
# Deleting a saved drive asks first; Cancel keeps it. Tapping a choice closes the list, so open it again after.
if tap_contains " KB" && tap_text "Delete" && sleep 1 && adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb shell cat /sdcard/ui.xml > "$OUT/ui-drive-delete.xml" && grep -q "Delete this recorded drive?" "$OUT/ui-drive-delete.xml"; then
  shot 8b2-saved-drive-delete-asks
  tap_text "Cancel" > /dev/null; sleep 1
  log "saved drives: Delete asks first"
else log "saved drives: FAILED (Delete didn't ask first)"; FAIL=1; adb shell input keyevent KEYCODE_BACK; sleep 1; fi
[ -n "$XY" ] && adb shell input tap $XY; sleep 2
if tap_contains " KB" && tap_text "Make a video overlay" && tap_contains "720p" && tap_text "Make video"; then
  READY=0; PCT=; LASTPCT=; STILL=0
  # Slow emulators (Android 10 encodes in software) can need more than 3 minutes for the video: after
  # 3 minutes, keep waiting while the percentage still moves, up to 7.5 minutes in all.
  for i in $(seq 1 150); do
    sleep 3
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-video.xml"
    grep -q "Video ready" "$OUT/ui-video.xml" && { READY=1; break; }
    grep -q "make the video" "$OUT/ui-video.xml" && break
    PCT=$(grep -o 'text="[0-9]\+%' "$OUT/ui-video.xml" | grep -o '[0-9]\+' | head -1)
    if [ -n "$PCT" ] && [ "$PCT" != "$LASTPCT" ]; then LASTPCT=$PCT; STILL=0; else STILL=$((STILL + 1)); fi
    [ $i -ge 60 ] && [ $STILL -ge 10 ] && break
  done
  shot 8-video-ready
  if [ $READY = 1 ]; then
    # Android can take a moment to finish writing it to Movies: try a few times.
    for k in 1 2 3 4 5; do SZ=$(pull_made overlay.mp4 Movies "$OUT/overlay.mp4"); [ -n "$SZ" ] && [ "$SZ" -gt 10000 ] && break; sleep 2; done; SZ=${SZ:-0}
    # Android 8 and 9 release builds keep the video private until it's shared; "Video ready" is the check there.
    [ "$SZ" = 0 ] && [ "$API" -lt 29 ] && ! adb shell run-as $PKG true 2>/dev/null && SZ=99999
    command -v ffmpeg > /dev/null && ffmpeg -loglevel error -y -ss 12 -i "$OUT/overlay.mp4" -frames:v 1 "$OUT/8-video-frame.png"
    # The route's mini-map sits above the trace panel, on the right: there, the frame isn't green.
    if [ -s "$OUT/8-video-frame.png" ]; then
      MAP=$(python3 - "$OUT/8-video-frame.png" <<'PY'
import sys, zlib, struct
d = open(sys.argv[1], 'rb').read(); i = 8; idat = b''; w = h = ctype = 0
while i < len(d):
    n = struct.unpack('>I', d[i:i+4])[0]; t = d[i+4:i+8]; body = d[i+8:i+8+n]
    if t == b'IHDR': w, h, _, ctype = struct.unpack('>IIBB', body[:10])
    if t == b'IDAT': idat += body
    i += 12 + n
bpp = {2: 3, 6: 4}.get(ctype, 3); raw = zlib.decompress(idat); stride = w * bpp; prev = bytearray(stride); rows = []
p = 0
for y in range(h):
    f = raw[p]; line = bytearray(raw[p+1:p+1+stride]); p += 1 + stride
    for x in range(stride):
        a = line[x-bpp] if x >= bpp else 0; b = prev[x]; c = prev[x-bpp] if x >= bpp else 0
        if f == 1: line[x] = (line[x] + a) & 255
        elif f == 2: line[x] = (line[x] + b) & 255
        elif f == 3: line[x] = (line[x] + (a + b) // 2) & 255
        elif f == 4:
            pa, pb, pc = abs(b - c), abs(a - c), abs(a + b - 2 * c)
            line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
    rows.append(line); prev = line
k = w / 1920.0; x0, x1, y0, y1 = int(1580 * k), int(1840 * k), int(520 * k), int(780 * k)
n = green = 0
for y in range(y0, y1, 4):
    for x in range(x0, x1, 4):
        r, g, b = rows[y][x*bpp], rows[y][x*bpp+1], rows[y][x*bpp+2]; n += 1
        if g > 180 and r < 90 and b < 90: green += 1
print(int(100 * (n - green) / max(n, 1)))
PY
)
      [ "${MAP:-0}" -ge 60 ] && log "video overlay: route mini-map shown" || { log "video overlay: FAILED (no mini-map, ${MAP:-0}% covered)"; FAIL=1; }
    fi
    DUR=$(command -v ffprobe > /dev/null && ffprobe -v error -show_entries format=duration -of csv=p=0 "$OUT/overlay.mp4")
    [ "$SZ" -gt 10000 ] && log "video overlay: made ($SZ bytes, ${DUR:-?} s)" || { log "video overlay: FAILED (file $SZ bytes)"; FAIL=1; }
    # The video stays in the reports, so a frame can be checked.
    tap_text "Done" > /dev/null || true
  else
    log "video overlay: FAILED (not ready${LASTPCT:+, stopped at $LASTPCT%})"; FAIL=1
  fi
else
  log "video overlay: FAILED (couldn't open the options)"; FAIL=1
fi
adb shell input keyevent KEYCODE_BACK; sleep 1

# Car scan: lists what the car reports (it needs a connection, so make sure the demo car is on).
# Tried twice: on a busy emulator the demo car is sometimes still connecting the first time.
SCAN=missing
for attempt in 1 2; do
  tap_tab Dashboard; sleep 2; connect_demo; sleep 2
  diag_top
  adb logcat -c
  if tap_scrolled "Scan what your car reports"; then
    sleep 8
    SEEN=0
    # The sheet's values update every second, so a screen dump can time out and return the
    # screen underneath: the app's own log line counts too.
    for i in 1 2 3 4 5; do
      adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-scan.xml" 2>/dev/null
      grep -q "What your car reports" "$OUT/ui-scan.xml" && { SEEN=1; break; }
      adb logcat -d -s OBD2Scan:I 2>/dev/null | grep -q "What your car reports: shown" && { SEEN=1; break; }; sleep 2
    done
    shot 12-car-scan
    adb shell input keyevent KEYCODE_BACK; sleep 2
    [ $SEEN = 1 ] && { SCAN=shown; break; } || SCAN="not shown"
  fi
done
case "$SCAN" in shown) log "car scan: shown" ;; missing) log "car scan: FAILED (row missing)"; FAIL=1 ;; *) log "car scan: FAILED (not shown)"; FAIL=1 ;; esac
# Deeper checks (read-only): readiness monitors, self-test results and other modules' codes,
# each read from the demo car. The app logs what it read under OBD2Deep.
deep_check() {   # $1 row title, $2 name for the log, $3 pattern the OBD2Deep log must match
  local ok=0
  for attempt in 1 2; do
    diag_top
    adb logcat -c
    if tap_scrolled "$1"; then
      for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do
        adb logcat -d -s OBD2Deep:I > "$OUT/deep-$2.txt" 2>/dev/null
        grep -Eq "$3" "$OUT/deep-$2.txt" && { ok=1; break; }; sleep 2
      done
      sleep 2; shot "13-$2"
      adb shell input keyevent KEYCODE_BACK; sleep 2
      [ $ok = 1 ] && break
    fi
  done
  if [ $ok = 1 ]; then log "$2: $(grep -Eo "$3.*" "$OUT/deep-$2.txt" | head -1 | cut -c1-120)"; else log "$2: FAILED ($(tail -1 "$OUT/deep-$2.txt" 2>/dev/null | cut -c1-120))"; FAIL=1; fi
}
deep_check "Readiness monitors" readiness "readiness: .*(complete|not complete)"
deep_check "Self-test results" self-tests "self-tests: [1-9]"
deep_check "Codes from other modules" modules "modules: .*ABS and stability control=C1145-1C"
deep_check "Enhanced diagnostics" enhanced "enhanced: .*Transmission fluid temperature=[0-9.]+ °C"
# EV battery: the demo car is petrol, so it reports no high-voltage battery (N/A, never a made-up value).
deep_check "EV battery" ev-battery "ev battery: 5B not listed, maker tried 0, answered none"
# Module information: the demo's ABS gives its part number.
INFO=0
diag_top
adb logcat -c
if tap_scrolled "Enhanced diagnostics"; then
  sleep 6
  if tap_scrolled "Read module information"; then
    for i in $(seq 1 30); do
      adb logcat -d -s OBD2Deep:I > "$OUT/deep-info.txt" 2>/dev/null
      grep -q "module info: .*Part number=1L8T-2C219-AB" "$OUT/deep-info.txt" && { INFO=1; break; }; sleep 3
    done
    sleep 2; shot 13-module-info
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 2
fi
[ $INFO = 1 ] && log "module information: ABS part number read" || { log "module information: FAILED ($(tail -1 "$OUT/deep-info.txt" 2>/dev/null | cut -c1-120))"; FAIL=1; }
# Search every address: the demo car has one module its make isn't known for, at 7A0.
SEARCH=0
diag_top
adb logcat -c
if tap_scrolled "Codes from other modules"; then
  sleep 8
  if tap_scrolled "Search every address"; then
    for i in $(seq 1 45); do
      adb logcat -d -s OBD2Deep:I > "$OUT/deep-search.txt" 2>/dev/null
      grep -q "search: .*Module at 7A0=none" "$OUT/deep-search.txt" && { SEARCH=1; break; }; sleep 3
    done
    sleep 2; shot 13-module-search
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 2
fi
[ $SEARCH = 1 ] && log "module search: found Module at 7A0" || { log "module search: FAILED ($(tail -1 "$OUT/deep-search.txt" 2>/dev/null | cut -c1-120))"; FAIL=1; }
# Second network: the demo adapter answers like an OBDLink, and its cluster has B1342 stored there.
SECOND=0
diag_top
adb logcat -c
if tap_scrolled "Codes from other modules"; then
  sleep 8
  if tap_scrolled "Search the second network"; then
    for i in $(seq 1 45); do
      adb logcat -d -s OBD2Deep:I > "$OUT/deep-second.txt" 2>/dev/null
      grep -q "second network: .*Instrument cluster=B1342" "$OUT/deep-second.txt" && { SECOND=1; break; }; sleep 3
    done
    sleep 2; shot 13b-second-network
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 2
fi
[ $SECOND = 1 ] && log "second network: cluster code read" || { log "second network: FAILED ($(tail -1 "$OUT/deep-second.txt" 2>/dev/null | cut -c1-120))"; FAIL=1; }
# App icon: choosing Cobalt switches the home-screen entry to its icon; then back to Racing green.
icon_entry() { adb shell dumpsys package $PKG 2>/dev/null | sed -n '/enabledComponents:/,/disabledComponents:/p' | grep -oE "$PKG\.(Icon[A-Za-z]+|MainActivity)" | head -1; }
ICON=fail
diag_top
if tap_scrolled "App icon" && sleep 2 && tap_text "Cobalt"; then
  sleep 5; E1=$(icon_entry)
  shot 13-app-icon
  # The app reopens itself from the new icon, on Diagnostics, rather than closing.
  TOP1=$(adb shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -c "$PKG")
  if diag_top && tap_scrolled "App icon" && sleep 2 && tap_text "Racing green"; then sleep 5; E2=$(icon_entry)
    TOP2=$(adb shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -c "$PKG")
    D2=$(adb shell dumpsys package $PKG 2>/dev/null | sed -n '/disabledComponents:/,/^ *[a-z]*Components:\|^$/p' | grep -c "$PKG.MainActivity")
    [ "$E1" = "$PKG.IconCobalt" ] && [ "${D2:-1}" = 0 ] && [ "${TOP1:-0}" = 1 ] && [ "${TOP2:-0}" = 1 ] && ICON=ok
  fi
fi
# Whatever happened, carry on from the default icon with the app open.
[ "${E2:-}" = "" ] && { adb shell pm enable $PKG/$PKG.MainActivity > /dev/null 2>&1; adb shell pm disable $PKG/$PKG.IconCobalt > /dev/null 2>&1; }
adb shell am start -W -n $PKG/.HomeActivity > /dev/null 2>&1; sleep 3
[ $ICON = ok ] && log "app icon: switched to Cobalt and back, app reopened each time" || { log "app icon: FAILED (after Cobalt: ${E1:-none}, app on top ${TOP1:-?}; back: ${E2:-none}, on top ${TOP2:-?}, MainActivity disabled ${D2:-?})"; FAIL=1; }
# Home-screen widget: offered to the launcher (adding one needs a person, so this checks it's listed).
if adb shell dumpsys appwidget 2>/dev/null | grep -q "$PKG/.widget.ObdWidget\|$PKG/$PKG.widget.ObdWidget"; then log "widget: offered to the home screen"; else log "widget: FAILED (not listed)"; FAIL=1; fi
# Widget readings: choose RPM as the first one and save.
WR=fail
diag_top; adb logcat -c
WSTEP="row"
if tap_scrolled "Widget readings"; then
  sleep 2; shot 13-widget-readings; WSTEP="Reading 1"
  if tap_contains "Reading 1"; then
    sleep 2; shot 13b-widget-reading-1; WSTEP="RPM"
    # The choices open on a sheet over the first one, at the top of the list, so RPM is in view.
    # (No downward swipe here: on a sheet that closes it, which a later step checks on purpose.)
    if tap_text "RPM"; then
      sleep 2; WSTEP="Save"
      if tap_text "Save"; then
        sleep 2; adb logcat -d -s OBD2Widget:I > "$OUT/widget-readings.txt" 2>/dev/null; WSTEP="log"
        grep -q "widget readings: 0C," "$OUT/widget-readings.txt" && WR=ok
      fi
    fi
  fi
fi
[ $WR = ok ] && log "widget readings: RPM chosen first" || { log "widget readings: FAILED (at $WSTEP: $(tail -1 "$OUT/widget-readings.txt" 2>/dev/null | cut -c1-100))"; FAIL=1; }
# Android Auto readings: put Boost in the first chosen tile and save.
AR=fail; ASTEP="row"
diag_top; adb logcat -c
if tap_scrolled "Android Auto readings"; then
  sleep 2; shot 13c-car-readings; ASTEP="Tile 3"
  if tap_contains "Tile 3"; then
    sleep 2; ASTEP="Boost"
    # Boost sits near the end of the list: scroll down to it if it isn't on screen.
    tap_text "Boost" > /dev/null || { adb shell input swipe 540 1500 540 900 300; sleep 1; tap_text "Boost" > /dev/null; } && {
      sleep 2; ASTEP="Save"
      if tap_text "Save"; then
        sleep 2; adb logcat -d -s OBD2Car:I > "$OUT/car-readings.txt" 2>/dev/null; ASTEP="log"
        grep -q "car readings: BOOST," "$OUT/car-readings.txt" && AR=ok
      fi
    }
  fi
fi
[ $AR = ok ] && log "android auto readings: Boost chosen first" || { log "android auto readings: FAILED (at $ASTEP: $(tail -1 "$OUT/car-readings.txt" 2>/dev/null | cut -c1-100))"; FAIL=1; }
# Swipe down closes one sheet at a time: Android Auto readings → Tile 3 opens a second sheet;
# the first swipe goes back to the tile list, the second back to Diagnostics.
SW=fail; SSTEP="row"
diag_top
if tap_scrolled "Android Auto readings"; then
  sleep 2; SSTEP="Tile 3"
  if tap_contains "Tile 3"; then
    sleep 2; SSTEP="first swipe"
    adb shell input swipe 540 1100 540 2300 200; sleep 2
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-swipe1.xml"
    # Only the top window is in the dump: Tile 4 shows only once the tile list is on top again.
    if grep -q 'text="Tile 4"' "$OUT/ui-swipe1.xml"; then
      SSTEP="second swipe"; shot 13d-swipe-back-to-tiles
      adb shell input swipe 540 1100 540 2300 200; sleep 2
      adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-swipe2.xml"
      if ! grep -q 'text="Tile 4"' "$OUT/ui-swipe2.xml" && grep -q 'Android Auto readings' "$OUT/ui-swipe2.xml"; then SW=ok; fi
    fi
  fi
fi
[ $SW = ok ] && log "swipe down: one sheet at a time" || { log "swipe down: FAILED (at $SSTEP)"; shot 13e-swipe-failed; FAIL=1; }
# Feedback: Report a problem opens the GitHub form with the app version filled in.
adb logcat -c; diag_top
if tap_scrolled "Report a problem"; then
  sleep 4; shot 13d-report-problem
  adb logcat -d -s OBD2Feedback:I > "$OUT/feedback.txt" 2>/dev/null
  grep -q "opening bug_report.yml (version [0-9]" "$OUT/feedback.txt" && log "report a problem: form opened ($(grep -o 'version [0-9.]*' "$OUT/feedback.txt" | tail -1))" || { log "report a problem: FAILED (not opened)"; FAIL=1; }
  # Close the browser (its first-run screens would sit over the app) and come back.
  adb shell am force-stop com.android.chrome 2>/dev/null; adb shell input keyevent KEYCODE_BACK; sleep 1
  adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 3; diag_top
else log "report a problem: FAILED (row not found)"; FAIL=1; fi
# Picture-in-picture: switch it on (it's under Reconnect automatically); it's checked at the end, going Home with the demo running.
PIPON=no
if adb shell pm list features 2>/dev/null | grep -q picture_in_picture; then
  diag_top
  if tap_scrolled "Picture-in-picture"; then PIPON=yes; sleep 1; shot 13c-pip-switch; else log "picture-in-picture: FAILED (switch not found)"; FAIL=1; fi
fi
# Faster live data: switch it on. The demo car is on CAN, so the rest of the tour's live readings
# (Dashboard readouts, graphs, Android Auto) go with the count added; they must all still show.
diag_top
if tap_scrolled "Faster live data"; then sleep 1; shot 13d-faster-live-data; log "faster live data: switched on"
else log "faster live data: FAILED (switch not found)"; FAIL=1; fi
# Dashboard readouts: swap fuel for intake air, and the Dashboard shows it.
diag_top
if tap_scrolled "Dashboard readouts" && tap_contains "Readout 2" && { sleep 1; shot 11a-readout-picker; true; } && tap_text "Intake air" && tap_text "Save"; then
  sleep 4
  tap_tab Dashboard; sleep 3; scroll_top
  shot 11-custom-readouts
  SEEN=0
  for i in 1 2 3 4 5 6; do
    # Clear the last dump first, so a failed dump can't be read as this screen.
    adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-slots.xml" 2>/dev/null
    grep -q 'content-desc="Intake air' "$OUT/ui-slots.xml" && { SEEN=1; break; }; sleep 2
  done
  # Release builds: the Dashboard readouts row on Diagnostics (a still screen) lists what's in use.
  if [ $SEEN = 0 ]; then
    diag_top
    find_scrolled 'text="[^"]*, Intake air' "$OUT/ui-slots-row.xml" && alive && SEEN=1
    tap_tab Dashboard; sleep 2
  fi
  # Newer Android can't always dump an animating screen; the saved choice and a running app also count.
  [ $SEEN = 0 ] && adb shell run-as $PKG cat shared_prefs/obd_reader.xml 2>/dev/null | grep -q 'dash_slots">05,0F' && alive && SEEN=1
  [ $SEEN = 1 ] && log "dashboard readouts: intake air shown" || { log "dashboard readouts: FAILED (not shown)"; FAIL=1; }
  # The odometer (the demo car's is six digits) on Readout 2, for the design check; then intake air again.
  diag_top
  if tap_scrolled "Dashboard readouts" && tap_contains "Readout 2"; then
    ODO=0
    # The picker lists about 90 readings and the odometer is near the end: long swipes.
    for i in $(seq 1 16); do
      tap_text "Odometer" > /dev/null && { ODO=1; break; }
      adb shell input swipe 540 2000 540 600 300; sleep 1
      [ $i = 4 ] && shot 11a2-readout-picker-scrolled
    done
    if [ $ODO = 1 ] && tap_text "Save"; then
      sleep 4; tap_tab Dashboard; sleep 4; scroll_top
      shot 11d-odometer-readout
      adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui-odometer.xml" 2>/dev/null
      grep -q 'content-desc="Odometer' "$OUT/ui-odometer.xml" && log "odometer readout: shown" || log "odometer readout: not seen in the screen dump (screenshot only)"
      # The same readout in the styles with their own readout tiles, for the design check. As in the
      # style loop above: disconnect so the screen is still enough to pick a style, then the demo car again.
      for ST in "Digital cockpit" "Cyberpunk" "Retro digital" "Rally stage" "Hairline" "Race telemetry" "Asphalt"; do
        SLUG=$(echo "$ST" | tr 'A-Z ' 'a-z-')
        tap_tab Dashboard; sleep 2; disconnect_app; close_trip || true
        if pick_style "$ST"; then
          connect_demo || { log "odometer readout ($ST): no Demo car (screenshot only)"; continue; }
          scroll_top; sleep 6
          [ "$ST" = Asphalt ] || shot "11d-odometer-readout-$SLUG"
        else log "odometer readout ($ST): style not picked (screenshot only)"; fi
      done
      alive || { log "odometer readout: FAILED (app stopped)"; FAIL=1; }
      diag_top
      tap_scrolled "Dashboard readouts" && tap_contains "Readout 2" && tap_text "Intake air" && tap_text "Save" && sleep 4
    else
      log "odometer readout: not in the picker (screenshot only)"; adb shell input keyevent KEYCODE_BACK; sleep 1
    fi
  fi
else
  log "dashboard readouts: FAILED (couldn't change)"; FAIL=1
fi
# Units: miles and Fahrenheit, then the Dashboard shows mph.
# Diagnostics keeps its scroll position, so start from the top and scroll down to the row.
diag_top
if tap_scrolled "Units" && tap_contains "Miles (mph" && tap_contains "Fahrenheit" && tap_text "Save"; then
  sleep 4; tap_tab Dashboard; sleep 4; scroll_top
  shot 13-imperial
  UNITS=0
  adb shell run-as $PKG cat shared_prefs/obd_reader.xml 2>/dev/null | grep -q 'units_mph" value="true' && UNITS=1
  # Release builds can't read the app's settings: the Units row on Diagnostics says what's in use.
  if [ $UNITS = 0 ]; then
    diag_top
    find_scrolled 'text="mph, °F' "$OUT/ui-units.xml" && UNITS=1
    tap_tab Dashboard; sleep 2
  fi
  [ $UNITS = 1 ] && alive && log "units: mph and °F saved" || { log "units: FAILED"; FAIL=1; }
else
  log "units: FAILED (couldn't change)"; FAIL=1
fi
adb shell dumpsys notification > "$OUT/notifications.txt" 2>/dev/null
grep -q "mId='alerts'" "$OUT/notifications.txt" && log "alerts channel: created" || { log "alerts channel: FAILED (missing)"; FAIL=1; }
alive && log "still running after tour: OK" || log "still running after tour: FAILED"
# Day and night: switching with the phone's dark mode. Turning it on picks a light day style and
# the dark one for night; dark mode on then switches (once the screen has been left alone a few
# seconds), with a fade. Then dark mode off and switching off again, back to the style from before.
DN=fail; DSTEP="Style"
tap_tab Dashboard > /dev/null; sleep 2; disconnect_app; tap_text "Done" > /dev/null || true
adb shell cmd uimode night no > /dev/null 2>&1; sleep 2; adb logcat -c
if open_style; then
  sleep 2; DSTEP="Day and night row"
  if list_find "Day and night"; then
    sleep 2; shot 15a-day-night-modes; DSTEP="dark mode option"
    if tap_contains "phone's dark mode"; then
      sleep 6; shot 15b-style-day-and-night; DSTEP="night switch"
      adb shell input keyevent KEYCODE_BACK; sleep 10
      adb shell cmd uimode night yes > /dev/null 2>&1; sleep 2
      # Some emulator images (Android 10) ignore the command: try the setting too, and if the phone
      # still isn't dark, there's nothing for the app to follow, so it can't be checked here.
      if ! adb shell am get-config 2>/dev/null | grep -q -- "-night-"; then
        adb shell settings put secure ui_night_mode 2 > /dev/null 2>&1; adb shell cmd uimode night yes > /dev/null 2>&1; sleep 3
      fi
      adb shell am get-config 2>/dev/null | grep -q -- "-night-" || DN=skip
      for i in $(seq 1 25); do adb logcat -d -s OBD2Style:I | grep -q "day/night:" && break; sleep 2; done
      sleep 3; shot 15c-night-style
      adb logcat -d -s OBD2Style:I > "$OUT/day-night.txt" 2>/dev/null
      adb shell cmd uimode night no > /dev/null 2>&1; sleep 12
      for i in $(seq 1 25); do [ "$(adb logcat -d -s OBD2Style:I | grep -c 'day/night:')" -ge 2 ] && break; sleep 2; done
      adb logcat -d -s OBD2Style:I > "$OUT/day-night.txt" 2>/dev/null
      shot 15d-day-style-again
      [ $DN != skip ] && [ "$(grep -c 'day/night:' "$OUT/day-night.txt")" -ge 2 ] && DN=ok
      adb shell settings put secure ui_night_mode 1 > /dev/null 2>&1
    fi
  fi
fi
# Switching off again (keeps the style showing).
app_front; open_style && sleep 2 && list_find "Day and night" && sleep 2 && tap_text "Off" && sleep 4 && adb shell input keyevent KEYCODE_BACK; sleep 2
if [ $DN = skip ]; then log "day and night: not checked (this emulator doesn't turn dark mode on by command)"
elif [ $DN = ok ]; then log "day and night: switched with the phone's dark mode and back ($(grep -o 'day/night: .*' "$OUT/day-night.txt" | tr '\n' ' '))"; else log "day and night: FAILED (at $DSTEP; $(grep -o 'day/night: .*' "$OUT/day-night.txt" 2>/dev/null | tr '\n' ' '))"; FAIL=1; fi
# Back up and restore: save a backup through Android's file picker, then restore it (disconnected).
# The section's heading lists "Back up and restore" too, so the row is found by its own help line.
backup_row() { for i in $(seq 1 30); do tap_contains "Keep a copy of your settings" && return 0; adb shell input swipe 540 1500 540 1000 300; sleep 1; done; return 1; }
BK=fail; BSTEP="row"
diag_top; adb logcat -c
if backup_row; then
  sleep 3; shot 16a-backup; BSTEP="Back up button"
  if tap_text "Back up"; then
    sleep 4; shot 16b-save-picker; BSTEP="picker Save"
    if tap_text "Save"; then
      for i in $(seq 1 15); do adb logcat -d -s OBD2Backup:I | grep -q "backup written" && break; sleep 2; done
      adb logcat -d -s OBD2Backup:I > "$OUT/backup.txt" 2>/dev/null; BSTEP="written"
      if grep -q "backup written: true" "$OUT/backup.txt"; then
        sleep 2; app_front; diag_top; BSTEP="row again"
        if backup_row && sleep 3 && tap_text "Restore"; then
          sleep 4; shot 16c-open-picker; BSTEP="pick the file"
          if tap_contains "OBD2Reader_backup"; then
            sleep 4; shot 16d-restore-preview; BSTEP="Restore button"
            grep -q "Restore this backup" "$OUT/ui.xml" || { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/ui.xml"; }
            for k in 1 2 3; do tap_text "Restore" && break; adb shell input swipe 540 1800 540 900 300; sleep 1; done
            for i in $(seq 1 15); do adb logcat -d -s OBD2Backup:I | grep -q "restored" && break; sleep 2; done
            adb logcat -d -s OBD2Backup:I > "$OUT/backup.txt" 2>/dev/null
            sleep 3; shot 16e-restored
            grep -q "restored [1-9]" "$OUT/backup.txt" && BK=ok
          fi
        fi
      fi
    fi
  fi
fi
app_front
# Connected again, as the steps after this expect (the new-code check needs a drive already under way).
tap_tab Dashboard > /dev/null; sleep 2; connect_demo; sleep 12
[ $BK = ok ] && log "back up and restore: saved and restored ($(grep -o 'restored .*' "$OUT/backup.txt" | head -1))" || { log "back up and restore: FAILED (at $BSTEP; $(tail -1 "$OUT/backup.txt" 2>/dev/null | cut -c1-120))"; FAIL=1; }
# Swiping sideways across the screen moves between tabs: Dashboard → Graphs, then back.
tap_tab Dashboard > /dev/null; sleep 2; adb logcat -c
adb shell input swipe 980 1300 100 1320 250; sleep 2
shot 14-swiped-to-graphs
adb shell input swipe 100 1300 980 1320 250; sleep 2
SW=$(adb logcat -d -s OBD2Swipe:I 2>/dev/null | grep -o "swiped to tab [0-9]" | tr '\n' ' ')
case "$SW" in *"tab 1"*"tab 0"*) log "swipe between tabs: OK" ;; *) log "swipe between tabs: FAILED (${SW:-no swipe seen})"; FAIL=1 ;; esac
# Android Auto tiles: debug builds draw them in every style, as the car would show them mid-drive.
if adb shell run-as $PKG ls > /dev/null 2>&1; then
  adb logcat -c
  adb shell am start -W -n $PKG/.HomeActivity --ez car_tiles true > /dev/null 2>&1
  for i in $(seq 1 40); do adb logcat -d -s OBD2CarTiles:V | grep -q "drew\|failed" && break; sleep 3; done
  adb logcat -d -s OBD2CarTiles:V > "$OUT/car-tiles.txt" 2>/dev/null
  mkdir -p "$OUT/car"
  for f in $(adb shell run-as $PKG ls files/car-tiles 2>/dev/null | tr -d '\r'); do adb exec-out run-as $PKG cat "files/car-tiles/$f" > "$OUT/car/$f"; done
  N=$(ls "$OUT/car" 2>/dev/null | wc -l)
  [ "$N" -ge 10 ] && log "Android Auto tiles: drawn in every style ($N sheets)" || { log "Android Auto tiles: FAILED ($N sheets: $(tail -1 "$OUT/car-tiles.txt" | cut -c1-120))"; FAIL=1; }
fi
# Open on screen, the phone doesn't lock, connected or not.
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 3
if adb shell dumpsys window windows 2>/dev/null | grep -A12 "Window{.*$PKG/$PKG\.\(MainActivity\|HomeActivity\)" | grep -q "KEEP_SCREEN_ON"; then log "screen stays on while open: OK"; else log "screen stays on while open: FAILED"; FAIL=1; fi
# Minimised (Home), the app keeps running in the background.
connect_demo
# New trouble code mid-drive (debug builds): the demo car starts reporting a pending P0300; within the
# 30-second code check a quiet notification appears (its own low-importance channel: no sound or pop-up).
if adb shell run-as $PKG ls > /dev/null 2>&1; then
  adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
  adb logcat -c
  adb shell am start -n $PKG/.HomeActivity --es demo_new_code P0300 > /dev/null 2>&1
  NC=no; for i in $(seq 1 25); do adb logcat -d -s OBD2Alerts:I | grep -q "new code P0300: quiet" && { NC=yes; break; }; sleep 2; done
  adb shell dumpsys notification --noredact > "$OUT/notifications-codes.txt" 2>/dev/null
  IMP=$(grep -A12 'mId=new_codes\|NotificationChannel{mId=.new_codes' "$OUT/notifications-codes.txt" | grep -o 'mImportance=[0-9]' | head -1)
  shot 12c-new-code
  if [ $NC = yes ] && grep -q "New trouble code P0300" "$OUT/notifications-codes.txt"; then log "new code while driving: quiet notification (${IMP:-importance ?})"; else log "new code while driving: FAILED (logged: $NC, ${IMP:-no channel})"; FAIL=1; fi
fi
# New version available (debug builds): the once-a-day background check is scheduled with Android's
# JobScheduler, and its notification (made-up version 9.9.9) is quiet and says which version is out.
if adb shell run-as $PKG ls > /dev/null 2>&1; then
  adb shell dumpsys jobscheduler > "$OUT/jobs.txt" 2>/dev/null
  grep -q "$PKG/.session.UpdateCheckJob" "$OUT/jobs.txt" && JS=yes || JS=no
  adb shell am start -n $PKG/.HomeActivity --ez update_notice_demo true > /dev/null 2>&1; sleep 3
  adb shell dumpsys notification --noredact > "$OUT/notifications-update.txt" 2>/dev/null
  UIMP=$(grep -A12 'NotificationChannel{mId=.new_versions' "$OUT/notifications-update.txt" | grep -o 'mImportance=[0-9]' | head -1)
  adb shell cmd statusbar expand-notifications > /dev/null 2>&1; sleep 2
  shot 12d-new-version
  adb shell cmd statusbar collapse > /dev/null 2>&1; sleep 1
  if [ $JS = yes ] && grep -q "Version 9.9.9 is available" "$OUT/notifications-update.txt"; then log "new version: quiet notification (${UIMP:-importance ?}), daily check scheduled"; else log "new version: FAILED (scheduled: $JS, ${UIMP:-no channel})"; FAIL=1; fi
fi
adb logcat -c
adb shell input keyevent KEYCODE_HOME; sleep 15
alive && log "minimised: still running" || { log "minimised: FAILED (app stopped)"; FAIL=1; }
# With Picture-in-picture on, Home floated the readings in a small window; opening the app again keeps the connection.
if [ $PIPON = yes ]; then
  shot 12a-picture-in-picture
  PIN=$(adb shell dumpsys activity activities 2>/dev/null | grep -ciE "mode=pinned|windowingMode=2|WINDOWING_MODE_PINNED")
  sleep 15
  adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 5
  adb logcat -d -s OBD2Pip:I OBD2Close:I > "$OUT/pip.txt" 2>/dev/null
  shot 12b0-back-from-pip
  # Coming back from the floating window takes a moment on slow phones: read it again if needed.
  DV2=$(view_flag demoButton); for i in 1 2 3; do [ "$DV2" = "?" ] || break; sleep 3; DV2=$(view_flag demoButton); done
  if grep -q "picture-in-picture: on" "$OUT/pip.txt" && alive && [ "$DV2" = "G" ]; then log "picture-in-picture: floated on Home and back, still connected (pinned=${PIN:-0})"; else log "picture-in-picture: FAILED ($(grep -c 'picture-in-picture: on' "$OUT/pip.txt") entries, pinned=${PIN:-0}, Demo car '${DV2:-?}')"; FAIL=1; fi
  adb shell input keyevent KEYCODE_HOME; sleep 3
fi
# Swiped away from Recents: the app stops its work.
adb logcat -c
adb shell input keyevent KEYCODE_APP_SWITCH; sleep 3
shot 12-recents
adb shell input swipe 540 1300 540 150 250; sleep 4
shot 12b-recents-after
if adb shell dumpsys activity recents 2>/dev/null | grep -q "A=.*$PKG\|realActivity=$PKG"; then
  log "closed from Recents: not checked (couldn't swipe the app away on this emulator)"
elif adb logcat -d -s OBD2Close:I 2>/dev/null | grep -q "closed: stopping"; then
  log "closed from Recents: stopped"
elif ! alive; then
  # The demo runs without the background service, so Android may end the whole app at once.
  log "closed from Recents: stopped (Android ended the app)"
else
  log "closed from Recents: FAILED (app didn't stop its work)"; FAIL=1
fi
adb shell input keyevent KEYCODE_HOME
# Start-up time: open the app from cold five times (stopped first; Android's own measure, up to
# its first frame) and log the middle one, with the app's own split of where a start's time went.
STARTS=""
for i in 1 2 3 4 5; do
  adb shell am force-stop $PKG; sleep 2
  T=$(timeout 60 adb shell am start -W -n $PKG/.MainActivity 2>/dev/null | tr -d '\r' | sed -n 's/^TotalTime: //p')
  [ -n "$T" ] && STARTS="$STARTS $T"
  sleep 5
  adb logcat -d -s OBD2Startup:I 2>/dev/null | grep "screen built" | tail -1 >> "$OUT/startup.txt"
done
adb shell input keyevent KEYCODE_HOME; sleep 2
MID=$(echo $STARTS | tr ' ' '\n' | sort -n | awk '{a[NR]=$1} END { if (NR) print a[int((NR+1)/2)] }')
if [ -n "$MID" ]; then log "start-up: ${MID} ms (middle of${STARTS} ms)"; else log "start-up: not measured"; fi
[ -s "$OUT/startup.txt" ] && log "start-up steps: $(tail -1 "$OUT/startup.txt" | sed 's/.*screen built/screen built/')"
adb logcat -d > "$OUT/logcat.txt"
if grep -q "FATAL EXCEPTION" "$OUT/logcat.txt" && grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "$PKG"; then
  log "crashes: FOUND"; grep -A20 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crash.txt"; exit 1
fi
log "crashes: none"

# Only the smoke checks fail this phone's job: the app installs, opens, connects to the demo car,
# shows each tab, reads codes, saves a report, checks for updates and keeps running. A check that
# finds the app stopped also counts. Every other tour check that failed is still reported (in
# result.txt, tour-failed.txt and as a warning on the run's page) but doesn't turn the run red,
# so a red run means something people would notice is broken. Privacy checks always block:
# the VIN must start hidden and hide again (keep any new privacy check in this list too).
SMOKE="^(install|open|car picker|demo|button 'Disconnect'|connected|graphs|diagnostics|code report|updates|new version|minimised|still running after tour): FAILED|app stopped|app not running|no hidden VIN on the card|second tap didn't hide it"
grep ": FAILED" "$OUT/result.txt" > "$OUT/failed.txt" || true
grep -E -v "$SMOKE" "$OUT/failed.txt" > "$OUT/tour-failed.txt" || true
grep -E "$SMOKE" "$OUT/failed.txt" > "$OUT/smoke-failed.txt" || true
[ -s "$OUT/tour-failed.txt" ] && log "tour: $(wc -l < "$OUT/tour-failed.txt" | tr -d ' ') other check(s) failed, not blocking"
if [ -s "$OUT/smoke-failed.txt" ]; then log "smoke: FAILED ($(wc -l < "$OUT/smoke-failed.txt" | tr -d ' ') check(s))"; exit 1; fi
log "smoke: all passed"
exit 0
