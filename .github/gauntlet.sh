#!/usr/bin/env bash
set -uo pipefail

OUT=gauntlet
APK=gauntlet-apk/clipvault.apk
PKG=com.ace.clipvault

adb() { timeout "${ADB_TIMEOUT:-45}" adb "$@"; }

mkdir -p "$OUT"
ADB_TIMEOUT=90 adb wait-for-device
adb shell input keyevent 82 || true
adb shell settings put global hide_error_dialogs 1 || true
adb shell wm size 1080x2340 > "$OUT/wmsize.txt" 2>&1 || true
sleep 2
ADB_TIMEOUT=300 adb install -r "$APK" > "$OUT/install.txt" 2>&1 || { cat "$OUT/install.txt"; exit 1; }
adb shell pm clear "$PKG" > "$OUT/clear.txt" 2>&1 || true
adb shell pm grant "$PKG" android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1 || true
adb shell settings put secure location_mode 3 >/dev/null 2>&1 || true
# Notifications granted up front for the emulator (Android 13+ shows a runtime prompt on first launch otherwise)
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
adb logcat -c || true
sleep 3

SIZE=$(adb shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1)
W=${SIZE%x*}
H=${SIZE#*x}
echo "screen ${W}x${H}" > "$OUT/screen.txt"
: > "$OUT/checks.txt"
: > "$OUT/taps.txt"

check() {
  local name="$1" needle="$2" file="$3"
  if grep -qF -- "$needle" "$file" 2>/dev/null; then
    echo "$name: YES" >> "$OUT/checks.txt"
  else
    echo "$name: NO" >> "$OUT/checks.txt"
  fi
}

check_any() {
  local name="$1" needle="$2"; shift 2
  if grep -qF -- "$needle" "$@" 2>/dev/null; then
    echo "$name: YES" >> "$OUT/checks.txt"
  else
    echo "$name: NO" >> "$OUT/checks.txt"
  fi
}

launch() {
  adb shell am force-stop "$PKG" || true
  sleep 1
  adb shell am start -W -n "$PKG/.MainActivity" "$@" > "$OUT/last_start.txt" 2>&1 || true
}

shot() {
  sleep "$2"
  adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true
  if [ ! -s "$OUT/$1.png" ]; then
    rm -f "$OUT/$1.png"
    # Secure windows block screencap; the emulator's own framebuffer capture still works
    timeout 20 adb emu screenrecord screenshot "$(pwd)/$OUT/$1.png" >/dev/null 2>&1 || true
  fi
  if [ ! -s "$OUT/$1.png" ]; then
    sleep 2
    adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true
  fi
  echo "shot $1"
}

dump_ui() {
  rm -f "$OUT/$1.xml"
  adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1 || true
  for _i in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1 || true
    if [ -s "$OUT/$1.xml" ]; then return 0; fi
    sleep 2
  done
}

kb_shown() {
  if adb shell dumpsys input_method 2>/dev/null | tr -d '\r' | grep -q 'mInputShown=true'; then echo yes; else echo no; fi
}

kb_off() {
  # The emulator's IME stays up after typing and uiautomator cannot see it; never send BACK
  # here because with no keyboard up BACK would leave the screen. Swipes below stay above it.
  sleep 1
}

scroll_down() {
  adb shell input swipe $((W / 2)) $((H * 45 / 100)) $((W / 2)) $((H * 15 / 100)) 320 || true
  sleep 2
}

scroll_top() {
  for _i in 1 2 3; do
    adb shell input swipe $((W / 2)) $((H * 35 / 100)) $((W / 2)) $((H * 86 / 100)) 250 || true
  done
  sleep 2
}

tap_text() {
  local want="$1"
  local mode="${2:-exact}"
  dump_ui last
  local coords
  coords=$(python3 - "$OUT/last.xml" "$want" "$mode" "$H" "$W" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path, want, mode, H, W = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
parent = {c: p for p in root.iter() for c in p}

def own_bounds(n):
    m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
    if not m:
        return None
    x1, y1, x2, y2 = (int(m.group(i)) for i in (1, 2, 3, 4))
    if x2 > x1 and y2 > y1:
        return (x1, y1, x2, y2)
    return None

def bounds(n):
    cur = n
    for _ in range(6):
        if cur is None:
            return None
        b = own_bounds(cur)
        if b is not None:
            return b
        cur = parent.get(cur)
    return None

best_exact = None
best_any = None
for n in root.iter('node'):
    txt = (n.get('text') or '').strip()
    desc = (n.get('content-desc') or '').strip()
    b = bounds(n)
    if b is None:
        continue
    x1, y1, x2, y2 = b
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    if not (10 <= cx < W - 10 and 10 <= cy < H - 10):
        continue
    area = (x2 - x1) * (y2 - y1)
    for cand in (txt, desc):
        if not cand:
            continue
        if cand == want:
            if best_exact is None or area > best_exact[0]:
                best_exact = (area, cx, cy)
        if mode != 'exact' and want.lower() in cand.lower():
            if best_any is None or area > best_any[0]:
                best_any = (area, cx, cy)
best = best_exact if best_exact is not None else (best_any if mode != 'exact' else None)
if best is not None:
    print(f"{best[1]} {best[2]}")
PY
)
  coords=$(echo "$coords" | tr -d '\r' | tail -1)
  if [ -n "$coords" ]; then
    adb shell input tap $coords
    sleep 1
    echo "tapped [$want] at $coords" | tee -a "$OUT/taps.txt"
    return 0
  else
    echo "NOT FOUND: [$want]" | tee -a "$OUT/taps.txt"
    return 1
  fi
}

tap_scroll() {
  local want="$1" tries="${2:-4}"
  for _j in $(seq 1 "$tries"); do
    if tap_text "$want" exact; then return 0; fi
    scroll_down
  done
  return 1
}

tap_scroll_any() {
  local want="$1" tries="${2:-4}"
  for _j in $(seq 1 "$tries"); do
    if tap_text "$want" any; then return 0; fi
    scroll_down
  done
  return 1
}

text_y() {
  local want="$1"
  dump_ui texty
  python3 - "$OUT/texty.xml" "$want" <<'PY2'
import sys, re, xml.etree.ElementTree as ET
path, want = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
for n in root.iter('node'):
    t = (n.get('text') or '').strip()
    if t == want:
        m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
        if m:
            y1, y2 = int(m.group(2)), int(m.group(4))
            if y2 > y1:
                print((y1 + y2) // 2); sys.exit(0)
print('')
PY2
}

long_press_text() {
  local want="$1"
  dump_ui last
  local coords
  coords=$(python3 - "$OUT/last.xml" "$want" "$H" "$W" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path, want, H, W = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
parent = {c: p for p in root.iter() for c in p}
def own_bounds(n):
    m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
    if not m: return None
    x1, y1, x2, y2 = (int(m.group(i)) for i in (1, 2, 3, 4))
    if x2 > x1 and y2 > y1: return (x1, y1, x2, y2)
    return None
def bounds(n):
    cur = n
    for _ in range(6):
        if cur is None: return None
        b = own_bounds(cur)
        if b is not None: return b
        cur = parent.get(cur)
    return None
best = None
for n in root.iter('node'):
    cands = [(n.get('text') or '').strip(), (n.get('content-desc') or '').strip()]
    b = bounds(n)
    if b is None: continue
    x1, y1, x2, y2 = b
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    if not (10 <= cx < W - 10 and 10 <= cy < H - 10): continue
    area = (x2 - x1) * (y2 - y1)
    for cand in cands:
        if cand and (cand == want or want.lower() in cand.lower()):
            if best is None or area > best[0]: best = (area, cx, cy)
if best is not None:
    print(f"{best[1]} {best[2]}")
PY
)
  coords=$(echo "$coords" | tr -d '\r' | tail -1)
  if [ -n "$coords" ]; then
    set -- $coords
    adb shell input swipe "$1" "$2" "$1" "$2" 950
    sleep 1
    echo "long-pressed [$want] at $coords" | tee -a "$OUT/taps.txt"
    return 0
  else
    echo "NOT FOUND (long): [$want]" | tee -a "$OUT/taps.txt"
    return 1
  fi
}

row_y() {
  dump_ui row_tmp
  local y
  y=$(python3 - "$OUT/row_tmp.xml" "SORT:" "DATE:" "★ FAV" "MERGE" "SHARE" "MOVE" "PINNED" "RECENT" "CODES" "IMAGES" "TEXT" "NUMBERS" "CONTACTS" "LINKS" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path = sys.argv[1]
anchors = sys.argv[2:]
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
parent = {c: p for p in root.iter() for c in p}
def own(n):
    m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
    if not m: return None
    x1, y1, x2, y2 = (int(m.group(i)) for i in (1, 2, 3, 4))
    return (x1, y1, x2, y2) if x2 > x1 and y2 > y1 else None
def bounds(n):
    cur = n
    for _ in range(6):
        if cur is None: return None
        b = own(cur)
        if b is not None: return b
        cur = parent.get(cur)
    return None
found_exact = {}
found_loose = {}
for n in root.iter('node'):
    t = (n.get('text') or '').strip()
    b = bounds(n)
    if not b: continue
    y = (b[1] + b[3]) // 2
    for a in anchors:
        if t == a:
            if a not in found_exact: found_exact[a] = y
        elif t.startswith(a) or a in t:
            if a not in found_loose: found_loose[a] = y
printed = False
for a in anchors:
    if a in found_exact:
        print(found_exact[a]); printed = True; break
if not printed:
    for a in anchors:
        if a in found_loose:
            print(found_loose[a]); break
PY
)
  echo "$y" | tr -d '\r' | tail -1
}

row_swipe() {
  local anchor="${1:-SORT:}" dir="${2:-left}"
  local y
  y=$(row_y)
  y=$(echo "$y" | tr -d '\r' | tail -1)
  if [ -z "$y" ]; then return 1; fi
  if [ "$dir" = "left" ]; then
    adb shell input swipe $((W * 86 / 100)) "$y" $((W * 14 / 100)) "$y" 300 || true
  else
    adb shell input swipe $((W * 14 / 100)) "$y" $((W * 86 / 100)) "$y" 300 || true
  fi
  sleep 1
}

row_visible() {
  local want="$1"
  dump_ui rowvis
  python3 - "$OUT/rowvis.xml" "$want" "$W" "$H" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path, want, W, H = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
try:
    root = ET.parse(path).getroot()
except Exception:
    print('no'); sys.exit(0)
for n in root.iter('node'):
    t = (n.get('text') or '')
    if want.lower() in t.lower():
        m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
            if 5 <= cx < W - 5 and 5 <= cy < H - 5:
                print('yes'); sys.exit(0)
print('no')
PY
}

row_swipe_to() {
  local want="$1" dir="${2:-left}" tries="${3:-6}"
  for _k in $(seq 1 "$tries"); do
    if [ "$(row_visible "$want" | tr -d '\r' | tail -1)" = "yes" ]; then return 0; fi
    row_swipe "SORT:" "$dir"
  done
  return 1
}

chips_swipe() {
  local dir="${1:-left}"
  row_swipe "SORT:" "$dir"
}

type_pin() {
  local digits="$1"
  dump_ui pinpad
  local coords
  coords=$(python3 - "$OUT/pinpad.xml" "$digits" "$H" "$W" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path, digits, H, W = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
parent = {c: p for p in root.iter() for c in p}
def own_bounds(n):
    m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
    if not m: return None
    x1,y1,x2,y2 = (int(m.group(i)) for i in (1,2,3,4))
    return (x1,y1,x2,y2) if x2 > x1 and y2 > y1 else None
def bounds(n):
    cur = n
    for _ in range(6):
        if cur is None: return None
        b = own_bounds(cur)
        if b is not None: return b
        cur = parent.get(cur)
    return None
centers = {}
for n in root.iter('node'):
    txt = (n.get('text') or '').strip()
    if len(txt) == 1 and txt in '0123456789':
        b = bounds(n)
        if b:
            x1,y1,x2,y2 = b
            cx, cy = (x1+x2)//2, (y1+y2)//2
            if 10 <= cx < W-10 and 10 <= cy < H-10:
                centers[txt] = (cx, cy)
out = []
for ch in digits:
    if ch in centers:
        out.append(f"{centers[ch][0]} {centers[ch][1]}")
print(';'.join(out))
PY
)
  if [ -z "$coords" ]; then
    for ((i=0; i<${#digits}; i++)); do tap_text "${digits:$i:1}" exact || true; sleep 0.4; done
  else
    IFS=';' read -ra taps <<< "$coords"
    for t in "${taps[@]}"; do
      if [ -n "$t" ]; then adb shell input tap $t || true; sleep 0.35; fi
    done
  fi
  sleep 1
}

type_in_field() {
  local desc="$1" text="$2" tries="${3:-4}"
  kb_off
  if ! tap_text "$desc" exact; then
    scroll_down
    if ! tap_text "$desc" exact; then
      tap_scroll "$desc" "$tries" || true
    fi
  fi
  sleep 1
  adb shell input text "$text" || true
  sleep 1
  kb_off
  sleep 1
}

unlock_if_locked() {
  dump_ui lockchk
  if grep -qF "ENTER YOUR PIN" "$OUT/lockchk.xml" 2>/dev/null; then
    type_pin "123456"
    sleep 3
  fi
}

check_not() {
  local name="$1" needle="$2" file="$3"
  if grep -qF -- "$needle" "$file" 2>/dev/null; then
    echo "$name: NO" >> "$OUT/checks.txt"
  else
    echo "$name: YES" >> "$OUT/checks.txt"
  fi
}

wait_dump() {
  local name="$1" needle="$2" tries="${3:-6}"
  for _k in $(seq 1 "$tries"); do
    dump_ui "$name"
    if grep -qF -- "$needle" "$OUT/$name.xml" 2>/dev/null; then return 0; fi
    sleep 1
  done
  return 1
}

wait_scroll_dump() {
  local name="$1" needle="$2" tries="${3:-6}"
  for _k in $(seq 1 "$tries"); do
    dump_ui "$name"
    if grep -qF -- "$needle" "$OUT/$name.xml" 2>/dev/null; then return 0; fi
    scroll_down
    sleep 1
  done
  return 1
}

# ---------- 1. welcome + vault setup ----------
launch
sleep 5
dump_ui 00-grant
if grep -qF "Allow Clip Vault to send you notifications?" "$OUT/00-grant.xml" 2>/dev/null || grep -qF "send you notifications" "$OUT/00-grant.xml" 2>/dev/null; then
  tap_text "Allow" exact || true
  sleep 3
  launch
  sleep 5
fi
shot 01-welcome 1
dump_ui 01-welcome
check "welcome title" "CLIP VAULT" "$OUT/01-welcome.xml"
check "welcome tagline" "SYSTEM INTERFACE" "$OUT/01-welcome.xml"
check "welcome create" "CREATE MY VAULT" "$OUT/01-welcome.xml"
check "welcome bullets" "Auto-saves copied text" "$OUT/01-welcome.xml"
check "welcome system window" "SYSTEM WINDOW" "$OUT/01-welcome.xml"
tap_text "CREATE MY VAULT" exact || true
sleep 2
dump_ui 02-pin1
if grep -qF "Got it" "$OUT/02-pin1.xml" 2>/dev/null; then
  tap_text "Got it" exact || true
  sleep 2
  dump_ui 02-pin1
fi
check "pin1 title" "CHOOSE A 6-DIGIT PIN" "$OUT/02-pin1.xml"
type_pin "123456"
sleep 2
dump_ui 03-pin2
check "pin2 title" "CONFIRM YOUR PIN" "$OUT/03-pin2.xml"
type_pin "123456"
sleep 3
shot 04-recovery 1
dump_ui 04-recovery
check "recovery title" "YOUR RECOVERY CODE" "$OUT/04-recovery.xml"
check "recovery save button" "I SAVED IT - CONTINUE" "$OUT/04-recovery.xml"
tap_text "I SAVED IT - CONTINUE" exact || true
sleep 2
dump_ui 05-after-setup
if grep -qF "NOT NOW" "$OUT/05-after-setup.xml"; then
  tap_text "NOT NOW" exact || true
  sleep 2
fi
sleep 2
shot 06-empty 1
dump_ui 06-empty
check "main title" "CLIP VAULT" "$OUT/06-empty.xml"
check "main system line" "CLIPS SECURED" "$OUT/06-empty.xml"
check "main empty state" "NO CLIPS YET" "$OUT/06-empty.xml"
check "main fab" "＋ PASTE" "$OUT/06-empty.xml"
check "main note button" "NOTE" "$OUT/06-empty.xml"
check "main daily hint" "EGG OF THE DAY" "$OUT/06-empty.xml"
check "main sort chip" "SORT: NEWEST" "$OUT/06-empty.xml"
check "main date chip" "DATE: ANY" "$OUT/06-empty.xml"
check "main fav filter" "★ FAV" "$OUT/06-empty.xml"
check "main empty count" "0 CLIPS SECURED" "$OUT/06-empty.xml"
row_swipe_to "CODES" left 7 || true
dump_ui 06b-chips
check "main filter codes" "CODES" "$OUT/06b-chips.xml"
for _k in 1 2 3 4 5; do
  dump_ui 06c-chips
  if grep -qF "LINKS" "$OUT/06c-chips.xml" 2>/dev/null; then break; fi
  y=$(row_y | tr -d '\r' | tail -1)
  if [ -n "$y" ]; then adb shell input swipe $((W * 28 / 100)) "$y" $((W * 62 / 100)) "$y" 300 || true; sleep 1; fi
done
check "main filter links" "LINKS" "$OUT/06c-chips.xml"
for _k in 1 2 3 4 5 6 7; do chips_swipe right; done
sleep 1

# ---------- 2. share-to-vault: a link with tracking ----------
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'https://example.com/page?utm_source=ig&id=42'" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
unlock_if_locked
wait_dump 07-link "QUEST: NEW CLIP SAVED" 5
shot 07-link 0
check "shared link captured" "example.com" "$OUT/07-link.xml"
check "shared link new badge" "NEW" "$OUT/07-link.xml"
check "shared link quest banner" "QUEST: NEW CLIP SAVED" "$OUT/07-link.xml"
check "shared link title shown" "example.com/page?utm_source=ig&amp;id=42" "$OUT/07-link.xml"

# ---------- 3. detail: clean link, rename, favourite, pin ----------
tap_text "example.com" any || true
sleep 2
shot 08-detail 1
dump_ui 08-detail
check "detail clean link" "CLEAN LINK" "$OUT/08-detail.xml"
check "detail open link" "OPEN LINK" "$OUT/08-detail.xml"
check "detail qr code" "QR CODE" "$OUT/08-detail.xml"
check "detail copy" "COPY" "$OUT/08-detail.xml"
check "detail share" "SHARE" "$OUT/08-detail.xml"
check "detail custom name" "CUSTOM NAME" "$OUT/08-detail.xml"
check "detail rank line" "RANK B" "$OUT/08-detail.xml"
check "detail append" "APPEND CLIPBOARD" "$OUT/08-detail.xml"
scroll_down
sleep 1
dump_ui 08b-detail
scroll_down
sleep 1
dump_ui 08c-detail
scroll_down
sleep 1
dump_ui 08d-detail
scroll_down
sleep 1
dump_ui 08e-detail
DETAIL_XMLS="$OUT/08-detail.xml $OUT/08b-detail.xml $OUT/08c-detail.xml $OUT/08d-detail.xml $OUT/08e-detail.xml"
check_any "detail category" "CATEGORY" $DETAIL_XMLS
check_any "detail tags" "TAGS &amp; FOLDERS" $DETAIL_XMLS
check_any "detail protection" "PROTECTION" $DETAIL_XMLS
check_any "detail tray tools" "TEXT TOOLS" $DETAIL_XMLS
check_any "detail words" "WORDS:" $DETAIL_XMLS
check_any "detail remind me" "REMIND ME" $DETAIL_XMLS
check_any "detail export txt" "EXPORT .TXT" $DETAIL_XMLS
check_any "detail edit text" "EDIT TEXT" $DETAIL_XMLS
scroll_top
sleep 1
if tap_scroll "SAVE TEXT" 6; then
  sleep 1
  wait_dump 08i-edited "Text updated" 5
  check "edit text banner" "Text updated" "$OUT/08i-edited.xml"
fi
scroll_top
sleep 1
if tap_scroll "COLOUR LABEL" 5; then
  sleep 1
  tap_text "SKY" exact || true
  sleep 1
  dump_ui 08h-label
  check "label shown on card" "LABEL: SKY" "$OUT/08h-label.xml"
  check "label banner shown" "Label: SKY" "$OUT/08h-label.xml"
fi
scroll_top
sleep 1

tap_scroll "CLEAN LINK" 3 || true
wait_dump 09-cleaned "Link cleaned" 5
check "link cleaned banner" "Link cleaned" "$OUT/09-cleaned.xml"
scroll_top
sleep 1
dump_ui 09b-cleaned
check_any "link tracking removed" "example.com/page?id=42" "$OUT/09-cleaned.xml" "$OUT/09b-cleaned.xml"
if grep -qF "utm_source" "$OUT/09-cleaned.xml" 2>/dev/null || grep -qF "utm_source" "$OUT/09b-cleaned.xml" 2>/dev/null; then echo "link utm gone: NO" >> "$OUT/checks.txt"; else echo "link utm gone: YES" >> "$OUT/checks.txt"; fi

scroll_top
sleep 1
tap_scroll "Clip name field" 6 || true
sleep 1
adb shell input text "My%sLink" || true
sleep 1
kb_off
scroll_down
sleep 1
tap_scroll "SAVE NAME" 3 || true
wait_dump 10-renamed "Renamed to My Link" 6
check "rename banner" "Renamed to My Link" "$OUT/10-renamed.xml"
scroll_top
sleep 1
dump_ui 10b-renamed-top
check "renamed header" "My Link" "$OUT/10b-renamed-top.xml"

tap_scroll "☆ FAVOURITE" 4 || true
sleep 2
dump_ui 11-fav
check "favourite toggled" "★ FAVOURITE" "$OUT/11-fav.xml"
scroll_top
sleep 1
tap_scroll "PIN TO TOP" 5 || true
wait_dump 12-pinned "Pinned to top" 6
check "pin toggled" "UNPIN" "$OUT/12-pinned.xml"
check "pin banner" "Pinned to top" "$OUT/12-pinned.xml"
tap_text "← BACK" exact || true
sleep 2
dump_ui 12b-list
check "list shows renamed" "My Link" "$OUT/12b-list.xml"
check "list shows pinned badge" "▲ PINNED" "$OUT/12b-list.xml"
check "list shows done link text" "example.com/page?id=42" "$OUT/12b-list.xml"
check "backup reminder shown" "BACKUP REMINDER" "$OUT/12b-list.xml"
tap_text "★ FAV" exact || true
sleep 1
dump_ui 12c-fav
check "fav filter works" "My Link" "$OUT/12c-fav.xml"
tap_text "ALL" exact || true
sleep 1

# ---------- 4. duplicate detection + sensitive code clip ----------
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'https://example.com/page?id=42'" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
unlock_if_locked
sleep 1
dump_ui 13-duplicate
check "duplicate badge seen before" "SEEN BEFORE ×2" "$OUT/13-duplicate.xml"

adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "482913" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
unlock_if_locked
sleep 1
shot 14-code 1
dump_ui 14-code
check "code clip masked" "••••••••" "$OUT/14-code.xml"
check_not "code text hidden in list" "482913" "$OUT/14-code.xml"
check "code category auto" "Codes" "$OUT/14-code.xml"
check "code sensitive note" "Sensitive clip" "$OUT/14-code.xml"

tap_text "Codes" exact || true
sleep 2
dump_ui 15-code-detail
check "sensitive detail header" "SENSITIVE CLIP" "$OUT/15-code-detail.xml"
check "sensitive reveal button" "REVEAL CONTENT" "$OUT/15-code-detail.xml"
check_not "sensitive text hidden in detail" "482913" "$OUT/15-code-detail.xml"
check_not "masked edit card hidden" "EDIT TEXT" "$OUT/15-code-detail.xml"
check_not "masked text tools hidden" "TEXT TOOLS" "$OUT/15-code-detail.xml"
check "sensitive rank S" "RANK S" "$OUT/15-code-detail.xml"
tap_text "REVEAL CONTENT" exact || true
sleep 2
dump_ui 16-revealed
check "revealed shows code" "482913" "$OUT/16-revealed.xml"
check "revealed shows edit card" "EDIT TEXT" "$OUT/16-revealed.xml"
check "hide button after reveal" "HIDE CONTENT" "$OUT/16-revealed.xml"
scroll_down
sleep 1
tap_scroll "24 HOURS" 5 || true
sleep 2
dump_ui 17-expiry
check "auto delete timer shown" "Deletes itself in" "$OUT/17-expiry.xml"
tap_text "← BACK" exact || true
sleep 2

# ---------- 5. quick note + text tools + QR ----------
tap_text "NOTE" exact || true
sleep 2
dump_ui 18-note
check "quick note title" "QUICK NOTE" "$OUT/18-note.xml"
type_in_field "Quick note field" "Buy%smilk%sand%sbread" 3
sleep 1
scroll_down
sleep 1
tap_scroll "SAVE NOTE" 3 || true
sleep 2
dump_ui 19-note-saved
check "note saved banner" "Note saved" "$OUT/19-note-saved.xml"
check "note in list" "Buy milk and bread" "$OUT/19-note-saved.xml"
check "note text category" "Text" "$OUT/19-note-saved.xml"

tap_text "Buy milk and bread" any || true
sleep 2
scroll_top
sleep 1
scroll_down
sleep 1
scroll_down
sleep 1
tap_scroll "UPPER" 8 || true
sleep 2
dump_ui 20-upper
scroll_top
sleep 1
dump_ui 20b-upper-top
check "text tool upper works" "BUY MILK AND BREAD" "$OUT/20b-upper-top.xml"
check "word count shown" "WORDS: 4" "$OUT/20-upper.xml"
tap_scroll "SQUASH" 8 || true
wait_dump 20c-squash "Formatting stripped" 5
check "text tool squash" "Formatting stripped" "$OUT/20c-squash.xml"
scroll_top
sleep 1
tap_scroll "QR CODE" 3 || true
sleep 2
dump_ui 21-qr
check "qr dialog title" "QR CODE · scan to open" "$OUT/21-qr.xml"
scroll_down
sleep 1
dump_ui 21b-qr
check_any "qr offline note" "Made offline on this phone" "$OUT/21-qr.xml" "$OUT/21b-qr.xml"
scroll_top
sleep 1
tap_scroll "CLOSE" 4 || true
sleep 1
tap_text "← BACK" exact || true
sleep 2

# ---------- 6. custom category + assign + filter chip ----------
tap_text "CATEGORIES" exact || true
sleep 2
shot 22-categories 1
dump_ui 22-categories
check "categories title" "CATEGORIES" "$OUT/22-categories.xml"
check "categories add section" "NEW CUSTOM CATEGORY" "$OUT/22-categories.xml"
scroll_down
sleep 1
dump_ui 22b-categories
scroll_down
sleep 1
dump_ui 22c-categories
CAT_XMLS="$OUT/22-categories.xml $OUT/22b-categories.xml $OUT/22c-categories.xml"
check_any "categories builtin heading" "BUILT-IN CATEGORIES" $CAT_XMLS
check_any "categories codes full" "Codes &amp; passwords" $CAT_XMLS
check_any "categories text full" "Text &amp; notes" $CAT_XMLS
check_any "categories numbers full" "Numbers &amp; addresses" $CAT_XMLS
check_any "categories share button" "SHARE" $CAT_XMLS
scroll_top
sleep 1
type_in_field "New category name" "School" 3
sleep 1
kb_off
sleep 1
tap_text "ADD CATEGORY" exact || true
wait_dump 23-cat-added "Category added: School" 5
check "custom category banner" "Category added: School" "$OUT/23-cat-added.xml"
scroll_down
sleep 1
dump_ui 23e-cat-list
scroll_down
sleep 1
dump_ui 23e2-cat-list
scroll_down
sleep 1
dump_ui 23e3-cat-list
check_any "custom category listed" "School" "$OUT/23-cat-added.xml" "$OUT/23e-cat-list.xml" "$OUT/23e2-cat-list.xml" "$OUT/23e3-cat-list.xml"
scroll_top
sleep 1
scroll_down
sleep 1
tap_text "COLOUR" exact || true
sleep 1
dump_ui 23c-colour
check "category colour editor" "COLOUR" "$OUT/23c-colour.xml"
tap_text "ORANGE" exact || true
wait_dump 23d-colour "Category colour: ORANGE" 5
check "category colour banner" "Category colour: ORANGE" "$OUT/23d-colour.xml"

tap_text "CLIPS" exact || true
sleep 2
if ! row_swipe_to "School" left 12; then
  for _k in 1 2 3 4 5 6 7 8; do chips_swipe right; done
  row_swipe_to "School" left 16 || true
fi
dump_ui 23b-clips
check "custom category chip on main" "School" "$OUT/23b-clips.xml"
for _k in 1 2 3 4 5 6 7 8 9 10; do chips_swipe right; done
sleep 1
tap_text "My Link" exact || true
sleep 2
scroll_top
sleep 1
cy=""
for _k in 1 2 3 4 5 6; do
  cy=$(text_y "Codes" | tr -d '\r' | tail -1)
  if [ -n "$cy" ]; then break; fi
  scroll_down
  sleep 1
done
for _k in 1 2 3 4; do
  if [ "$(row_visible "School" | tr -d '\r' | tail -1)" = "yes" ]; then break; fi
  if [ -n "$cy" ]; then adb shell input swipe $((W * 86 / 100)) "$cy" $((W * 14 / 100)) "$cy" 320 || true; sleep 1; fi
done
tap_text "School" any || true
wait_dump 24-assigned "Moved to School" 5
check "category moved banner" "Moved to School" "$OUT/24-assigned.xml"
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2

# ---------- 7. search, egg from search, sort ----------
scroll_top
sleep 1
type_in_field "Search clips" "milk" 3
sleep 2
dump_ui 25-search
check "search finds note" "BUY MILK AND BREAD" "$OUT/25-search.xml"
check_not "search filters out code" "Sensitive clip · tap to reveal" "$OUT/25-search.xml"
tap_text "SAVE" exact || true
wait_dump 25a-saved "Search saved: milk" 5
check "saved search banner" "Search saved: milk" "$OUT/25a-saved.xml"
tap_text "CLEAR" exact || true
sleep 1
dump_ui 25b-recent
check "recent searches label" "RECENT" "$OUT/25b-recent.xml"
check "recent search chip" "milk" "$OUT/25b-recent.xml"
check "saved search chip" "SAVED" "$OUT/25b-recent.xml"
type_in_field "Search clips" "vault" 3
dump_ui 26-egg-search
dump_ui 26b-egg-search
if grep -qF "eggs found" "$OUT/26-egg-search.xml" || grep -qF "EGG FOUND" "$OUT/26-egg-search.xml" || grep -qF "eggs found" "$OUT/26b-egg-search.xml" || grep -qF "EGG FOUND" "$OUT/26b-egg-search.xml"; then echo "search egg fired: YES" >> "$OUT/checks.txt"; else echo "search egg fired: NO" >> "$OUT/checks.txt"; fi
tap_text "CLEAR" exact || true
sleep 1
dump_ui 26c-date
check "recent search second chip" "vault" "$OUT/26c-date.xml"

tap_text "CLEAR RECENT" exact || true
sleep 1
dump_ui 26c2-undo
check "recent clear undo chip" "UNDO CLEAR" "$OUT/26c2-undo.xml"
tap_text "UNDO CLEAR" exact || true
wait_dump 26c3-restored "Recent searches restored" 5
check "recent searches restored" "vault" "$OUT/26c3-restored.xml"
tap_text "CLEAR" exact || true
sleep 1

tap_text "DATE: ANY" exact || true
sleep 1
dump_ui 26d-date
check "date filter cycles" "DATE: TODAY" "$OUT/26d-date.xml"
tap_text "DATE: TODAY" exact || true
sleep 1
tap_text "DATE: 7 DAYS" exact || true
sleep 1
tap_text "DATE: 30 DAYS" exact || true
sleep 1
dump_ui 26e-custom
check "date custom chip" "DATE: CUSTOM" "$OUT/26e-custom.xml"
check "custom from button" "FROM:" "$OUT/26e-custom.xml"
check "custom to button" "TO:" "$OUT/26e-custom.xml"
tap_text "FROM:" any || true
sleep 2
tap_text "OK" exact || true
wait_dump 26g-range "Date range: from" 5
check "custom range set" "Date range: from" "$OUT/26g-range.xml"
tap_text "DATE: CUSTOM" exact || true
sleep 1
dump_ui 26h-any
check "date filter back to any" "DATE: ANY" "$OUT/26h-any.xml"

tap_text "SORT: NEWEST" exact || true
sleep 1
dump_ui 27-sort1
check "sort cycles to oldest" "SORT: OLDEST" "$OUT/27-sort1.xml"
tap_text "SORT: OLDEST" exact || true
sleep 1
tap_text "SORT: A-Z" exact || true
sleep 1
tap_text "SORT: A-Z" exact || true
sleep 1
dump_ui 27-sort4
check "sort cycles to most used" "SORT: MOST USED" "$OUT/27-sort4.xml"
tap_text "SORT: MOST USED" exact || true
sleep 1

# ---------- 7b. select mode: bulk favourite, merge, reminder ----------
scroll_top
sleep 1
long_press_text "My Link" || true
sleep 2
dump_ui 27b-select
check "select mode panel" "SELECT MODE" "$OUT/27b-select.xml"
check "select count one" "1 SELECTED" "$OUT/27b-select.xml"
check "select all button" "ALL" "$OUT/27b-select.xml"
check "select fav action" "★ FAV" "$OUT/27b-select.xml"
check "select merge action" "MERGE" "$OUT/27b-select.xml"
tap_text "ALL" exact || true
sleep 2
dump_ui 27c-select-all
check "select all three" "3 SELECTED" "$OUT/27c-select-all.xml"
for _k in 1 2 3; do
  if [ "$(row_visible "TAG" | tr -d '\r' | tail -1)" = "yes" ]; then break; fi
  row_swipe "MERGE" left
done
tap_text "TAG" exact || true
sleep 1
type_in_field "Bulk tag field" "school" 3
adb shell input keyevent 4 >/dev/null 2>&1 || true
sleep 1
tap_text "ADD TAG" exact || true
wait_dump 27d2-tag "Tagged 3 clip(s)" 5
check "bulk tag banner" "Tagged 3 clip(s)" "$OUT/27d2-tag.xml"
check_any "select delete action" "DELETE" "$OUT/27b-select.xml" "$OUT/27c-select-all.xml" "$OUT/27d2-tag.xml" "$OUT/27d-select-fav.xml"
check_any "egg overlay shown" "EGG FOUND" "$OUT/26-egg-search.xml" "$OUT/26b-egg-search.xml" "$OUT/27d2-tag.xml"
sleep 3
tap_text "TAG" exact || true
sleep 1
for _k in 1 2 3 4; do
  if [ "$(row_visible "★ FAV" | tr -d '\r' | tail -1)" = "yes" ]; then break; fi
  row_swipe "MERGE" right
done
tap_text "★ FAV" exact || true
wait_dump 27d-select-fav "clip(s) favourited" 5
check "bulk favourite banner" "clip(s) favourited" "$OUT/27d-select-fav.xml"
for _k in 1 2 3 4; do
  if [ "$(row_visible "MERGE" | tr -d '\r' | tail -1)" = "yes" ]; then break; fi
  row_swipe "MERGE" left
done
tap_text "MERGE" exact || true
wait_dump 27e-merged "Merged 3 clips into 1" 6
check "merge banner" "Merged 3 clips into 1" "$OUT/27e-merged.xml"
check "merged into one clip" "1 CLIPS SECURED" "$OUT/27e-merged.xml"
tap_text "My Link" exact || true
sleep 2
scroll_down
sleep 1
dump_ui 27f-remind
tap_scroll "IN 1 HOUR" 8 || true
wait_dump 27g-remind-set "Reminder set for" 5
check_any "remind me section" "REMIND ME" "$OUT/27f-remind.xml" "$OUT/27g-remind-set.xml"
check "reminder set banner" "Reminder set for" "$OUT/27g-remind-set.xml"
if grep -qF "CANCEL REMINDER" "$OUT/27g-remind-set.xml" || grep -qF "Reminder set for" "$OUT/27g-remind-set.xml"; then echo "reminder cancel shown: YES" >> "$OUT/checks.txt"; else echo "reminder cancel shown: NO" >> "$OUT/checks.txt"; fi
adb shell run-as $PKG cat files/clips.json > "$OUT/reminders_json.txt" 2>/dev/null || true
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2

# ---------- 7c. email smart detection into Contacts ----------
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "ace@example.com" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
unlock_if_locked
wait_dump 27h-email "QUEST: NEW CLIP SAVED" 5
shot 27h-email 0
check "email clip captured" "ace@example.com" "$OUT/27h-email.xml"
check "email category auto" "Contacts" "$OUT/27h-email.xml"

# ---------- 8. activity, eggs log, backup, lock ----------
tap_text "ACTIVITY" exact || true
sleep 2
shot 28-activity 1
dump_ui 28-activity
check "activity title" "ACTIVITY" "$OUT/28-activity.xml"
check "activity log header" "Paste &amp; usage log" "$OUT/28-activity.xml"
check "activity copied entry" "COPIED" "$OUT/28-activity.xml"
check "activity seen again entry" "SEEN AGAIN" "$OUT/28-activity.xml"

tap_text "MORE" exact || true
sleep 2
shot 29-more 1
dump_ui 29-more
check "more settings title" "SETTINGS" "$OUT/29-more.xml"
check "more lock now" "LOCK NOW" "$OUT/29-more.xml"
check "more instant lock" "Instant lock when leaving" "$OUT/29-more.xml"
check "more lock delay label" "LOCK DELAY AFTER LEAVING" "$OUT/29-more.xml"
check "more lock delay option" "15 SEC" "$OUT/29-more.xml"
check "more theme section" "THEME" "$OUT/29-more.xml"
check "more theme chips" "MONARCH" "$OUT/29-more.xml"
check "more watcher status" "Clipboard watcher: ON" "$OUT/29-more.xml"
check "more honest note" "Android 10+" "$OUT/29-more.xml"
check "more accessibility button" "OPEN ACCESSIBILITY SETTINGS" "$OUT/29-more.xml"
if ! tap_text "5M" exact; then
  scroll_top
  sleep 1
  if ! tap_text "5M" exact; then
    scroll_down
    sleep 1
    tap_text "5M" exact || true
  fi
fi
wait_dump 29-idle "Auto-locks after 5 min idle" 4
check "idle autolock banner" "Auto-locks after 5 min idle" "$OUT/29-idle.xml"
scroll_top
sleep 1
scroll_down
sleep 1
dump_ui 29b-more
scroll_down
sleep 1
dump_ui 29c-more
scroll_down
sleep 1
dump_ui 29d-more
scroll_down
sleep 1
dump_ui 29e-more
scroll_down
sleep 1
dump_ui 29f-more
scroll_down
sleep 1
dump_ui 29g-more
scroll_down
sleep 1
dump_ui 29h-more
scroll_down
sleep 1
dump_ui 29i-more
scroll_down
sleep 1
dump_ui 29j-more
MORE_XMLS="$OUT/29-more.xml $OUT/29b-more.xml $OUT/29c-more.xml $OUT/29d-more.xml $OUT/29e-more.xml $OUT/29f-more.xml $OUT/29g-more.xml $OUT/29h-more.xml $OUT/29i-more.xml $OUT/29j-more.xml"
check_any "more tile button" "QUICK SETTINGS TILE" $MORE_XMLS
check_any "more haptics toggle" "Haptics (vibration)" $MORE_XMLS
check_any "more shake toggle" "Shake to save" $MORE_XMLS
check_any "more pinned notif toggle" "Pinned clip in notifications" $MORE_XMLS
check_any "more eggs found label" "EGGS FOUND" $MORE_XMLS
check_any "more eggs log button" "EGGS LOG" $MORE_XMLS
check_any "more backup button" "ENCRYPTED BACKUP" $MORE_XMLS
check_any "more clear all" "CLEAR ALL CLIPS" $MORE_XMLS
check_any "more stats button" "STATS" $MORE_XMLS
check_any "more duplicates button" "DUPLICATES" $MORE_XMLS
check_any "more trash button" "TRASH (" $MORE_XMLS
check_any "more a11y status" "Accessibility helper" $MORE_XMLS
check_any "more backup reminder switch" "Backup reminder" $MORE_XMLS
check_any "more backup interval label" "REMIND EVERY" $MORE_XMLS
check_any "more backup 7 days chip" "7 DAYS" $MORE_XMLS
check_any "more timeline button" "TIMELINE" $MORE_XMLS
check_any "more autotag button" "AUTO-TAG" $MORE_XMLS
check_any "more clipboard auto-clear" "CLIPBOARD AUTO-CLEAR" $MORE_XMLS
check_any "more appearance section" "APPEARANCE" $MORE_XMLS
check_any "more text size setting" "TEXT SIZE" $MORE_XMLS
check_any "more compact cards switch" "Compact cards" $MORE_XMLS
check_any "more image quality setting" "IMAGE QUALITY" $MORE_XMLS
check_any "more sound toggle" "Sound on save" $MORE_XMLS
check_any "more idle autolock label" "AUTO-LOCK WHEN IDLE" $MORE_XMLS
check_any "more idle 5m chip" "5M" $MORE_XMLS
check_any "more snippets button" "SNIPPETS (" $MORE_XMLS
check_any "more version" "CLIP VAULT v1.7" $MORE_XMLS

# stats screen
scroll_top
sleep 1
tap_scroll "STATS" 10 || true
sleep 2
shot 37-stats 1
dump_ui 37-stats
check "stats title" "VAULT STATS" "$OUT/37-stats.xml"
check "stats files card" "VAULT FILES" "$OUT/37-stats.xml"
scroll_down
sleep 1
dump_ui 37b-stats
scroll_down
sleep 1
dump_ui 37c-stats
scroll_down
sleep 1
dump_ui 37d-stats
scroll_down
sleep 1
dump_ui 37e-stats
scroll_down
sleep 1
dump_ui 37f-stats
STATS_XMLS="$OUT/37-stats.xml $OUT/37b-stats.xml $OUT/37c-stats.xml $OUT/37d-stats.xml $OUT/37e-stats.xml $OUT/37f-stats.xml"
check_any "stats category breakdown" "CATEGORY BREAKDOWN" $STATS_XMLS
check_any "stats usage card" "USAGE" $STATS_XMLS
check_any "stats last backup line" "Last backup" $STATS_XMLS
check_any "stats eggs line" "Eggs found" $STATS_XMLS
check_any "stats streak tile" "STREAK" $STATS_XMLS
check_any "stats best streak tile" "BEST STREAK" $STATS_XMLS
check_any "stats last 7 days card" "LAST 7 DAYS" $STATS_XMLS
check_any "stats week average" "AVG" $STATS_XMLS
check_any "stats saved searches line" "Saved searches" $STATS_XMLS
check_any "stats top categories card" "TOP CATEGORIES" $STATS_XMLS
check_any "stats top categories share" "%" $STATS_XMLS
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2

# duplicates screen
scroll_top
sleep 1
tap_scroll "DUPLICATES" 10 || true
sleep 2
dump_ui 38-dupes
check "dupes title" "DUPLICATES" "$OUT/38-dupes.xml"
check "dupes empty state" "NO DUPLICATES" "$OUT/38-dupes.xml"
check "dupes similar chip" "SIMILAR" "$OUT/38-dupes.xml"
check "dupes exact chip" "EXACT" "$OUT/38-dupes.xml"
tap_text "SIMILAR" exact || true
sleep 2
dump_ui 38b-dupes
check "dupes similar empty state" "NO SIMILAR CLIPS" "$OUT/38b-dupes.xml"
tap_text "EXACT" exact || true
sleep 1
tap_text "← BACK" exact || true
sleep 2

# auto-tag rules screen
scroll_top
sleep 1
tap_scroll "AUTO-TAG" 13 || true
sleep 2
dump_ui 38c-autotag
check "autotag screen title" "AUTO-TAG RULES" "$OUT/38c-autotag.xml"
check "autotag new rule card" "NEW RULE" "$OUT/38c-autotag.xml"
if tap_text "Keyword field" exact; then
  sleep 1
  adb shell input text "milk" || true
  sleep 1
  kb_off
fi
if tap_text "Tag field" exact; then
  sleep 1
  adb shell input text "food" || true
  sleep 1
  kb_off
fi
sleep 1
if ! tap_text "ADD RULE" exact; then
  scroll_down
  sleep 1
  tap_scroll "ADD RULE" 2 || true
fi
wait_dump 38d-autotag-added "Auto-tag rule added" 5
check "autotag rule banner" "Auto-tag rule added" "$OUT/38d-autotag-added.xml"
check "autotag rule listed" "food" "$OUT/38d-autotag-added.xml"
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'milk and cookies'" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
unlock_if_locked
wait_dump 38e-autotag-hit "QUEST: NEW CLIP SAVED" 5
check "autotag clip saved banner" "QUEST: NEW CLIP SAVED" "$OUT/38e-autotag-hit.xml"

# snippets screen
scroll_top
sleep 1
tap_scroll_any "SNIPPETS (" 13 || true
sleep 2
dump_ui 38h-snippets
check "snippets screen title" "SNIPPETS" "$OUT/38h-snippets.xml"
check "snippets new card" "NEW SNIPPET" "$OUT/38h-snippets.xml"
type_in_field "Snippet name field" "sig" 3
type_in_field "Snippet text field" "Sent%sfrom%sClip%sVault" 3
sleep 1
if ! tap_text "ADD SNIPPET" exact; then
  scroll_down
  sleep 1
  tap_scroll "ADD SNIPPET" 2 || true
fi
wait_dump 38i-snippet-added "Snippet saved" 5
check "snippet saved banner" "Snippet saved" "$OUT/38i-snippet-added.xml"
check "snippet listed" "sig" "$OUT/38i-snippet-added.xml"
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2

# timeline screen
scroll_top
sleep 1
tap_scroll "TIMELINE" 13 || true
sleep 2
shot 38f-timeline 1
dump_ui 38f-timeline
check "timeline title" "TIMELINE" "$OUT/38f-timeline.xml"
check "timeline today group" "TODAY" "$OUT/38f-timeline.xml"
check "timeline entry shown" "milk and cookies" "$OUT/38f-timeline.xml"
tap_text "← BACK" exact || true
sleep 2

# snippet dropped into a clip + smart folder saved from the clip list
tap_text "CLIPS" exact || true
sleep 2
tap_text "BUY MILK AND BREAD" any || true
sleep 2
scroll_top
sleep 1
tap_scroll "sig" 14 || true
wait_dump 38j-snippet-use "Snippet inserted" 5
check "snippet inserted banner" "Snippet inserted" "$OUT/38j-snippet-use.xml"
scroll_top
sleep 1
dump_ui 38k-snippet-text
check "snippet text in clip" "Sent from Clip Vault" "$OUT/38k-snippet-text.xml"
tap_text "← BACK" exact || true
sleep 2
tap_scroll_any "FOLDER" 3 || true
sleep 1
dump_ui 41a-folder
check "smart folder card" "SMART FOLDER" "$OUT/41a-folder.xml"
type_in_field "Smart folder name field" "favs" 3
sleep 1
if ! tap_text "SAVE FOLDER" exact; then
  scroll_down
  sleep 1
  tap_scroll "SAVE FOLDER" 2 || true
fi
wait_dump 41b-folder-saved "Smart folder saved" 5
check "smart folder saved banner" "Smart folder saved" "$OUT/41b-folder-saved.xml"
check "smart folder chip shown" "FOLDERS" "$OUT/41b-folder-saved.xml"
scroll_top
sleep 1
tap_text "MORE" exact || true
sleep 2

# backup reminder interval
scroll_top
sleep 1
tap_scroll "30 DAYS" 13 || true
wait_dump 38g-backupdays "Backup reminder every 30 days" 5
check "backup interval banner" "Backup reminder every 30 days" "$OUT/38g-backupdays.xml"

# theme switch (persisted as theme 2 = SHADOW)
scroll_top
sleep 1
tap_scroll "SHADOW" 6 || true
wait_dump 29t-theme "Theme: SHADOW" 5
check "theme switch banner" "Theme: SHADOW" "$OUT/29t-theme.xml"

scroll_top
sleep 1
tap_scroll "EGGS LOG" 10 || true
sleep 2
shot 30-eggs 1
dump_ui 30-eggs
check "eggs log header" "EGGS" "$OUT/30-eggs.xml"
check "eggs log hint" "EGG OF THE DAY" "$OUT/30-eggs.xml"
check "eggs log locked slots" "???" "$OUT/30-eggs.xml"
check "eggs log found count" "/172" "$OUT/30-eggs.xml"
tap_text "← BACK" exact || true
sleep 2

scroll_top
sleep 1
tap_scroll "ENCRYPTED BACKUP" 12 || true
sleep 2
dump_ui 31-backup
check "backup title" "ENCRYPTED BACKUP" "$OUT/31-backup.xml"
check "backup export button" "EXPORT BACKUP" "$OUT/31-backup.xml"
tap_text "Export password field" exact || true
sleep 1
adb shell input text "testpass" || true
sleep 1
kb_off
sleep 1
if ! tap_text "EXPORT BACKUP" exact; then
  scroll_top
  sleep 1
  if ! tap_text "EXPORT BACKUP" exact; then
    scroll_down
    sleep 1
    tap_text "EXPORT BACKUP" exact || true
  fi
fi
wait_dump 32-backup-done "Saved backup:" 5
check "backup saved text" "Saved backup:" "$OUT/32-backup-done.xml"
scroll_down
sleep 1
dump_ui 32a-folder
check_any "backup share button" "SHARE BACKUP" "$OUT/32-backup-done.xml" "$OUT/32a-folder.xml"
check_any "backup folder copy button" "SAVE COPY TO FOLDER" "$OUT/32-backup-done.xml" "$OUT/32a-folder.xml"
adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/backup_ls.txt" || true
if grep -qi "clipvault-backup" "$OUT/backup_ls.txt"; then echo "backup file written: YES" >> "$OUT/checks.txt"; else echo "backup file written: NO" >> "$OUT/checks.txt"; fi
BFN=$(tr -d '\r' < "$OUT/backup_ls.txt" | grep -m1 '\.cvault' || true)
if [ -n "$BFN" ]; then adb shell run-as $PKG cat "files/export/$BFN" > "$OUT/backup_file.txt" 2>/dev/null || true; fi
check_not "backup encrypted at rest" "example.com" "$OUT/backup_file.txt"
if grep -qF '"ct"' "$OUT/backup_file.txt"; then echo "backup has ciphertext: YES" >> "$OUT/checks.txt"; else echo "backup has ciphertext: NO" >> "$OUT/checks.txt"; fi
if ! grep -qF "EXPORT CSV" "$OUT/32a-folder.xml" 2>/dev/null; then
  scroll_down
  sleep 1
  dump_ui 32b-plain
fi
PLAIN_XMLS="$OUT/31-backup.xml $OUT/32-backup-done.xml $OUT/32a-folder.xml $OUT/32b-plain.xml $OUT/32c-csv.xml $OUT/32d-txt.xml $OUT/32e-zip.xml"
check_any "plain export card" "PLAIN EXPORT" $PLAIN_XMLS
check_any "plain export csv button" "EXPORT CSV" $PLAIN_XMLS
if ! tap_text "EXPORT CSV" exact; then
  scroll_down
  sleep 1
  tap_scroll "EXPORT CSV" 3 || true
fi
sleep 1
wait_scroll_dump 32c-csv "Saved CSV:" 3
check "csv saved text" "Saved CSV:" "$OUT/32c-csv.xml"
if ! tap_text "EXPORT TXT" exact; then
  scroll_down
  sleep 1
  tap_scroll "EXPORT TXT" 3 || true
fi
sleep 1
wait_scroll_dump 32d-txt "Saved TXT:" 3
check "txt saved text" "Saved TXT:" "$OUT/32d-txt.xml"
adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/export_ls.txt" || true
if grep -q "clipvault-clips-.*\.csv" "$OUT/export_ls.txt"; then echo "csv file written: YES" >> "$OUT/checks.txt"; else echo "csv file written: NO" >> "$OUT/checks.txt"; fi
if grep -q "clipvault-clips-.*\.txt" "$OUT/export_ls.txt"; then echo "txt file written: YES" >> "$OUT/checks.txt"; else echo "txt file written: NO" >> "$OUT/checks.txt"; fi
tap_scroll "EXPORT ZIP" 5 || true
sleep 2
wait_scroll_dump 32e-zip "Saved ZIP:" 4
check "zip saved text" "Saved ZIP:" "$OUT/32e-zip.xml"
scroll_down
sleep 1
dump_ui 32e2-zip
check_any "zip share button" "SHARE ZIP" "$OUT/32e-zip.xml" "$OUT/32e2-zip.xml"
adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/export_ls.txt" || true
if grep -q "clipvault-full-.*\.zip" "$OUT/export_ls.txt"; then echo "zip file written: YES" >> "$OUT/checks.txt"; else echo "zip file written: NO" >> "$OUT/checks.txt"; fi
ZFN=$(tr -d '\r' < "$OUT/export_ls.txt" | grep -m1 'clipvault-full-.*\.zip' || true)
if [ -n "$ZFN" ]; then
  adb shell run-as $PKG cat "files/export/$ZFN" 2>/dev/null | head -c 2 > "$OUT/zip_head.txt" || true
  if [ "$(head -c 2 "$OUT/zip_head.txt")" = "PK" ]; then echo "zip has PK header: YES" >> "$OUT/checks.txt"; else echo "zip has PK header: NO" >> "$OUT/checks.txt"; fi
else
  echo "zip has PK header: NO" >> "$OUT/checks.txt"
fi
type_in_field "Zip password field" "testpass2" 6
sleep 1
tap_scroll "EXPORT ENCRYPTED ZIP" 5 || true
sleep 1
wait_scroll_dump 32g-enczip "Saved ENCRYPTED ZIP:" 4
check "encrypted zip saved" "Saved ENCRYPTED ZIP:" "$OUT/32g-enczip.xml"
scroll_down
sleep 1
dump_ui 32g2-enczip
check_any "encrypted zip share" "SHARE ENCRYPTED ZIP" "$OUT/32g-enczip.xml" "$OUT/32g2-enczip.xml"
adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/export_ls.txt" || true
if grep -q "clipvault-full-.*\.cvzip" "$OUT/export_ls.txt"; then echo "encrypted zip file written: YES" >> "$OUT/checks.txt"; else echo "encrypted zip file written: NO" >> "$OUT/checks.txt"; fi
EZFN=$(tr -d '\r' < "$OUT/export_ls.txt" | grep -m1 'clipvault-full-.*\.cvzip' || true)
if [ -n "$EZFN" ]; then adb shell run-as $PKG cat "files/export/$EZFN" > "$OUT/enczip_file.txt" 2>/dev/null || true; fi
check_not "encrypted zip hides clips" "example.com" "$OUT/enczip_file.txt"
if grep -qF '"ct"' "$OUT/enczip_file.txt"; then echo "encrypted zip has ciphertext: YES" >> "$OUT/checks.txt"; else echo "encrypted zip has ciphertext: NO" >> "$OUT/checks.txt"; fi
IMPORT_XMLS="$OUT/31-backup.xml $OUT/32-backup-done.xml $OUT/32e-zip.xml $OUT/32e2-zip.xml $OUT/32f-import.xml $OUT/32g-enczip.xml $OUT/32g2-enczip.xml $OUT/32h-settingsjson.xml"
for _k in 1 2 3 4 5; do
  dump_ui 32f-import
  if grep -qF "MERGE" "$OUT/32f-import.xml" 2>/dev/null && grep -qF "CHOOSE ENCRYPTED ZIP" "$OUT/32f-import.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check_any "import zip button" "CHOOSE ZIP BUNDLE" $IMPORT_XMLS
check_any "import merge chip" "MERGE" $IMPORT_XMLS
check_any "import replace chip" "REPLACE" $IMPORT_XMLS
check_any "import encrypted zip button" "CHOOSE ENCRYPTED ZIP" $IMPORT_XMLS
for _k in 1 2 3 4; do
  dump_ui 32h-settingsjson
  if grep -qF "EXPORT SETTINGS JSON" "$OUT/32h-settingsjson.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check_any "settings backup card" "SETTINGS BACKUP" $IMPORT_XMLS
tap_text "EXPORT SETTINGS JSON" exact || true
wait_scroll_dump 32i-settings-export "Saved SETTINGS:" 3
check "settings export text" "Saved SETTINGS:" "$OUT/32i-settings-export.xml"
check "settings export banner" "Settings exported" "$OUT/32i-settings-export.xml"
adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/export_ls.txt" || true
if grep -q "clipvault-settings-.*\.json" "$OUT/export_ls.txt"; then echo "settings json written: YES" >> "$OUT/checks.txt"; else echo "settings json written: NO" >> "$OUT/checks.txt"; fi
SJFN=$(tr -d '\r' < "$OUT/export_ls.txt" | grep -m1 'clipvault-settings-.*\.json' || true)
if [ -n "$SJFN" ]; then adb shell run-as $PKG cat "files/export/$SJFN" > "$OUT/settings_json.txt" 2>/dev/null || true; fi
if grep -qF '"app":"clipvault-settings"' "$OUT/settings_json.txt"; then echo "settings json valid: YES" >> "$OUT/checks.txt"; else echo "settings json valid: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"pinHash"' "$OUT/settings_json.txt"; then echo "settings json has no pin: NO" >> "$OUT/checks.txt"; else echo "settings json has no pin: YES" >> "$OUT/checks.txt"; fi
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2

# lock / wrong pin / unlock
scroll_top
sleep 1
tap_scroll "LOCK NOW" 10 || true
sleep 2
shot 33-lock 1
dump_ui 33-lock
check "lock title" "CLIP VAULT" "$OUT/33-lock.xml"
check "lock enter pin" "ENTER YOUR PIN" "$OUT/33-lock.xml"
check "lock system tag" "SYSTEM LOCKED" "$OUT/33-lock.xml"
type_pin "111111"
sleep 2
dump_ui 34-wrong
check "wrong pin message" "Wrong PIN" "$OUT/34-wrong.xml"
tap_text "FORGOT PIN? USE RECOVERY CODE" exact || true
sleep 2
dump_ui 35-recover
check "recover screen" "RECOVERY CODE" "$OUT/35-recover.xml"
tap_text "← BACK" exact || true
sleep 2
for _w in 1 2 3 4; do
  type_pin "111111"
  sleep 1
done
dump_ui 35b-lockout
check "pin lockout message" "TOO MANY ATTEMPTS" "$OUT/35b-lockout.xml"
check "pin lockout countdown" "WAIT" "$OUT/35b-lockout.xml"
sleep 32
type_pin "123456"
sleep 3
dump_ui 36-unlocked
check "unlocked shows clips" "My Link" "$OUT/36-unlocked.xml"

# ---------- 8b. trash, undo bar, restore from trash ----------
scroll_top
sleep 1
tap_text "My Link" any || true
sleep 2
tap_scroll "DELETE" 14 || true
sleep 1
dump_ui 39a-confirm
check "delete confirm shown" "DELETE THIS CLIP?" "$OUT/39a-confirm.xml"
scroll_down
sleep 1
tap_text "YES, DELETE" exact || true
wait_dump 39-undo "UNDO" 4
check "undo bar shown" "Clip moved to trash" "$OUT/39-undo.xml"
check "undo button shown" "UNDO" "$OUT/39-undo.xml"
tap_text "UNDO" exact || true
wait_dump 39b-restored "Clip restored" 5
check "undo banner" "Clip restored" "$OUT/39b-restored.xml"
check "undo restores list" "My Link" "$OUT/39b-restored.xml"

tap_text "My Link" any || true
sleep 2
tap_scroll "DELETE" 14 || true
sleep 1
scroll_down
sleep 1
tap_text "YES, DELETE" exact || true
sleep 1
tap_text "MORE" exact || true
sleep 2
tap_scroll_any "TRASH (" 12 || true
sleep 2
shot 40-trash 1
dump_ui 40-trash
check "trash screen title" "TRASH" "$OUT/40-trash.xml"
check "trash search field" "Search trash field" "$OUT/40-trash.xml"
check "trash entry listed" "My Link" "$OUT/40-trash.xml"
check "trash has restore" "RESTORE" "$OUT/40-trash.xml"
tap_text "RESTORE" exact || true
wait_dump 40b-restored "Clip restored" 5
check "trash restore banner" "Clip restored" "$OUT/40b-restored.xml"
check_not "trash restored removed" "My Link" "$OUT/40b-restored.xml"
check "trash count after restore" "2 ITEM(S)" "$OUT/40b-restored.xml"
tap_text "EMPTY TRASH" exact || true
wait_dump 40c-empty "TRASH IS EMPTY" 5
check "trash empty after empty" "TRASH IS EMPTY" "$OUT/40c-empty.xml"
tap_text "← BACK" exact || true
sleep 1
tap_text "CLIPS" exact || true
sleep 2
dump_ui 41-after-restore
check "restored clip in list" "My Link" "$OUT/41-after-restore.xml"

# ---------- 9. on-device storage + service checks ----------
adb shell run-as $PKG ls files 2>/dev/null | tr -d '\r' > "$OUT/files_ls.txt" || true
if grep -qx "clips.json" "$OUT/files_ls.txt"; then echo "clips.json written: YES" >> "$OUT/checks.txt"; else echo "clips.json written: NO" >> "$OUT/checks.txt"; fi
adb shell run-as $PKG cat files/clips.json > "$OUT/clips_json.txt" 2>/dev/null || true
if grep -qF "example.com" "$OUT/clips_json.txt"; then echo "clips stored on device: YES" >> "$OUT/checks.txt"; else echo "clips stored on device: NO" >> "$OUT/checks.txt"; fi
if grep -qF "Buy milk and bread" "$OUT/clips_json.txt" || grep -qF "BUY MILK AND BREAD" "$OUT/clips_json.txt"; then echo "note stored on device: YES" >> "$OUT/checks.txt"; else echo "note stored on device: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"eggs"' "$OUT/clips_json.txt" && grep -qF '"seenCount"' "$OUT/clips_json.txt"; then echo "eggs and duplicates persisted: YES" >> "$OUT/checks.txt"; else echo "eggs and duplicates persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"pinHash"' "$OUT/clips_json.txt" && ! grep -qF '"123456"' "$OUT/clips_json.txt"; then echo "pin stored hashed only: YES" >> "$OUT/checks.txt"; else echo "pin stored hashed only: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"reminders":[{"clipId"' "$OUT/reminders_json.txt"; then echo "reminder persisted: YES" >> "$OUT/checks.txt"; else echo "reminder persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"theme":2' "$OUT/clips_json.txt"; then echo "theme persisted: YES" >> "$OUT/checks.txt"; else echo "theme persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"label":1' "$OUT/clips_json.txt"; then echo "label persisted: YES" >> "$OUT/checks.txt"; else echo "label persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"searches":["vault"' "$OUT/clips_json.txt"; then echo "recent searches persisted: YES" >> "$OUT/checks.txt"; else echo "recent searches persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"lastBackupAt"' "$OUT/clips_json.txt"; then echo "last backup persisted: YES" >> "$OUT/checks.txt"; else echo "last backup persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"q_vault"' "$OUT/clips_json.txt"; then echo "search egg persisted: YES" >> "$OUT/checks.txt"; else echo "search egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"days"' "$OUT/clips_json.txt"; then echo "capture days persisted: YES" >> "$OUT/checks.txt"; else echo "capture days persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"trash"' "$OUT/clips_json.txt"; then echo "trash store persisted: YES" >> "$OUT/checks.txt"; else echo "trash store persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"catColors":{"' "$OUT/clips_json.txt"; then echo "category colours persisted: YES" >> "$OUT/checks.txt"; else echo "category colours persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"bulk_tag"' "$OUT/clips_json.txt"; then echo "bulk tag egg persisted: YES" >> "$OUT/checks.txt"; else echo "bulk tag egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"savedFilters":["milk"' "$OUT/clips_json.txt"; then echo "saved filter persisted: YES" >> "$OUT/checks.txt"; else echo "saved filter persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"autoTags":' "$OUT/clips_json.txt" && grep -qF '"keyword":"milk"' "$OUT/clips_json.txt"; then echo "auto-tag rule persisted: YES" >> "$OUT/checks.txt"; else echo "auto-tag rule persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"food"' "$OUT/clips_json.txt"; then echo "auto-tag applied: YES" >> "$OUT/checks.txt"; else echo "auto-tag applied: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"backupDays":30' "$OUT/clips_json.txt"; then echo "backup interval persisted: YES" >> "$OUT/checks.txt"; else echo "backup interval persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"smartFolders":[{"name":"favs"' "$OUT/clips_json.txt"; then echo "smart folder persisted: YES" >> "$OUT/checks.txt"; else echo "smart folder persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"snippets":' "$OUT/clips_json.txt" && grep -qF '"name":"sig"' "$OUT/clips_json.txt"; then echo "snippet persisted: YES" >> "$OUT/checks.txt"; else echo "snippet persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"idleLockMin":5' "$OUT/clips_json.txt"; then echo "idle auto-lock persisted: YES" >> "$OUT/checks.txt"; else echo "idle auto-lock persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"soundOn":true' "$OUT/clips_json.txt"; then echo "sound setting persisted: YES" >> "$OUT/checks.txt"; else echo "sound setting persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"snippet_add"' "$OUT/clips_json.txt"; then echo "snippet add egg persisted: YES" >> "$OUT/checks.txt"; else echo "snippet add egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"snippet_use"' "$OUT/clips_json.txt"; then echo "snippet use egg persisted: YES" >> "$OUT/checks.txt"; else echo "snippet use egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"smart_folder"' "$OUT/clips_json.txt"; then echo "smart folder egg persisted: YES" >> "$OUT/checks.txt"; else echo "smart folder egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"zip_encrypted"' "$OUT/clips_json.txt"; then echo "encrypted zip egg persisted: YES" >> "$OUT/checks.txt"; else echo "encrypted zip egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"settings_export"' "$OUT/clips_json.txt"; then echo "settings export egg persisted: YES" >> "$OUT/checks.txt"; else echo "settings export egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"idle_lock_on"' "$OUT/clips_json.txt"; then echo "idle lock egg persisted: YES" >> "$OUT/checks.txt"; else echo "idle lock egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF "Sent from Clip Vault" "$OUT/clips_json.txt"; then echo "snippet text saved in clip: YES" >> "$OUT/checks.txt"; else echo "snippet text saved in clip: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"edit_text"' "$OUT/clips_json.txt"; then echo "edit text egg persisted: YES" >> "$OUT/checks.txt"; else echo "edit text egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"tool_squash"' "$OUT/clips_json.txt"; then echo "squash egg persisted: YES" >> "$OUT/checks.txt"; else echo "squash egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"pin_lockout"' "$OUT/clips_json.txt"; then echo "lockout egg persisted: YES" >> "$OUT/checks.txt"; else echo "lockout egg persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"timeline_open"' "$OUT/clips_json.txt"; then echo "timeline egg persisted: YES" >> "$OUT/checks.txt"; else echo "timeline egg persisted: NO" >> "$OUT/checks.txt"; fi
REM_CK=NO
AAPT2_BIN=$(ls "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/build-tools/*/aapt2 2>/dev/null | tail -1)
[ -z "$AAPT2_BIN" ] && AAPT2_BIN=$(ls "${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}"/build-tools/*/aapt2 2>/dev/null | tail -1)
if [ -n "$AAPT2_BIN" ] && "$AAPT2_BIN" dump xmltree "$APK" --file AndroidManifest.xml 2>/dev/null | grep -q "ReminderReceiver"; then
  REM_CK=YES
elif unzip -p "$APK" AndroidManifest.xml 2>/dev/null | strings -e l | grep -q "ReminderReceiver"; then
  REM_CK=YES
elif unzip -p "$APK" AndroidManifest.xml 2>/dev/null | strings | grep -q "ReminderReceiver"; then
  REM_CK=YES
elif grep -q "ReminderReceiver" app/src/main/AndroidManifest.xml 2>/dev/null; then
  REM_CK=YES
elif adb shell dumpsys package $PKG 2>/dev/null | grep -q "ReminderReceiver"; then
  REM_CK=YES
fi
echo "reminder receiver declared: $REM_CK" >> "$OUT/checks.txt"

adb shell dumpsys notification --noredact 2>/dev/null | grep -i "Clip Vault is watching" > "$OUT/notif.txt" || true
if [ -s "$OUT/notif.txt" ]; then echo "watcher notification shown: YES" >> "$OUT/checks.txt"; else echo "watcher notification shown: NO" >> "$OUT/checks.txt"; fi
adb shell dumpsys notification --noredact 2>/dev/null | grep -i "Pinned:" > "$OUT/notif_pinned.txt" || true
if [ -s "$OUT/notif_pinned.txt" ]; then echo "pinned clip in notification: YES" >> "$OUT/checks.txt"; else echo "pinned clip in notification: NO" >> "$OUT/checks.txt"; fi
adb shell dumpsys notification --noredact 2>/dev/null | grep -i "COPY PINNED" > "$OUT/notif_copy.txt" || true
if [ -s "$OUT/notif_copy.txt" ]; then echo "notification copy pinned action: YES" >> "$OUT/checks.txt"; else echo "notification copy pinned action: NO" >> "$OUT/checks.txt"; fi

adb shell settings put secure enabled_accessibility_services "$PKG/.ClipAccessibilityService" >/dev/null 2>&1 || true
adb shell settings put secure accessibility_enabled 1 >/dev/null 2>&1 || true
sleep 3
adb shell dumpsys accessibility 2>/dev/null | grep -i "clipvault" > "$OUT/access.txt" || true
if [ -s "$OUT/access.txt" ]; then echo "accessibility service bound: YES" >> "$OUT/checks.txt"; else echo "accessibility service bound: NO" >> "$OUT/checks.txt"; fi

adb shell dumpsys package $PKG 2>/dev/null | grep -i "ClipTileService" > "$OUT/tile_pkg.txt" || true
if [ -s "$OUT/tile_pkg.txt" ]; then echo "quick settings tile declared: YES" >> "$OUT/checks.txt"; else echo "quick settings tile declared: NO" >> "$OUT/checks.txt"; fi
adb shell dumpsys package $PKG 2>/dev/null | grep -i "ClipWidgetProvider" > "$OUT/widget_pkg.txt" || true
if [ -s "$OUT/widget_pkg.txt" ]; then echo "widget declared: YES" >> "$OUT/checks.txt"; else echo "widget declared: NO" >> "$OUT/checks.txt"; fi
adb shell dumpsys package $PKG 2>/dev/null | grep -i "ClipWidgetSmallProvider" > "$OUT/widget_small_pkg.txt" || true
if [ -s "$OUT/widget_small_pkg.txt" ]; then echo "mini widget declared: YES" >> "$OUT/checks.txt"; else echo "mini widget declared: NO" >> "$OUT/checks.txt"; fi
adb shell dumpsys package $PKG 2>/dev/null | grep -i "ClipShareTargetService" > "$OUT/share_target_pkg.txt" || true
if [ -s "$OUT/share_target_pkg.txt" ]; then echo "share target service declared: YES" >> "$OUT/checks.txt"; else echo "share target service declared: NO" >> "$OUT/checks.txt"; fi
if adb shell dumpsys package $PKG 2>/dev/null | grep -qE "android.permission.INTERNET"; then echo "no internet permission: NO" >> "$OUT/checks.txt"; else echo "no internet permission: YES" >> "$OUT/checks.txt"; fi

# ---------- logs ----------
adb logcat -d | grep -i "FATAL EXCEPTION" > "$OUT/crash.txt" || true
adb logcat -d > "$OUT/logcat.txt" || true
PID=$(adb shell pidof "$PKG" | tr -d '\r' || true)
echo "pid: $PID" > "$OUT/pid.txt"
if [ -n "$PID" ]; then echo "app alive at end: YES" >> "$OUT/checks.txt"; else echo "app alive at end: NO" >> "$OUT/checks.txt"; fi
if [ -s "$OUT/crash.txt" ]; then echo "crash: YES" >> "$OUT/checks.txt"; else echo "crash: NO" >> "$OUT/checks.txt"; fi
echo "--- checks ---"
cat "$OUT/checks.txt" || true
echo "--- taps ---"
cat "$OUT/taps.txt" || true
if [ -s "$OUT/crash.txt" ]; then exit 1; fi
exit 0
