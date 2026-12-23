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

check_not() {
  local name="$1" needle="$2" file="$3"
  if grep -qF -- "$needle" "$file" 2>/dev/null; then
    echo "$name: NO" >> "$OUT/checks.txt"
  else
    echo "$name: YES" >> "$OUT/checks.txt"
  fi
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
check "main fav filter" "★ FAV" "$OUT/06-empty.xml"
check "main filter links" "LINKS" "$OUT/06-empty.xml"
check "main filter codes" "CODES" "$OUT/06-empty.xml"
check "main empty count" "0 CLIPS SECURED" "$OUT/06-empty.xml"

# ---------- 2. share-to-vault: a link with tracking ----------
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'https://example.com/page?utm_source=ig&id=42'" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
shot 07-link 1
dump_ui 07-link
check "shared link captured" "example.com" "$OUT/07-link.xml"
check "shared link new badge" "NEW" "$OUT/07-link.xml"
check "shared link quest banner" "QUEST: NEW CLIP SAVED" "$OUT/07-link.xml"
check "shared link trimmed title" "example.com/page?utm_source=ig&…" "$OUT/07-link.xml"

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
check "detail category" "CATEGORY" "$OUT/08-detail.xml"
check "detail rank line" "RANK B" "$OUT/08-detail.xml"
check "detail tags" "TAGS & FOLDERS" "$OUT/08-detail.xml"
check "detail protection" "PROTECTION" "$OUT/08-detail.xml"
check "detail tray tools" "TEXT TOOLS" "$OUT/08-detail.xml"
check "detail words" "WORDS:" "$OUT/08-detail.xml"
check "detail append" "APPEND CLIPBOARD" "$OUT/08-detail.xml"

tap_scroll "CLEAN LINK" 3 || true
sleep 2
scroll_top
sleep 1
dump_ui 09-cleaned
check "link cleaned banner" "Link cleaned" "$OUT/09-cleaned.xml"
check "link tracking removed" "example.com/page?id=42" "$OUT/09-cleaned.xml"
check_not "link utm gone" "utm_source" "$OUT/09-cleaned.xml"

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
sleep 2
dump_ui 10-renamed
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
sleep 2
dump_ui 12-pinned
check "pin toggled" "UNPIN" "$OUT/12-pinned.xml"
check "pin banner" "Pinned to top" "$OUT/12-pinned.xml"
tap_text "← BACK" exact || true
sleep 2
dump_ui 12b-list
check "list shows renamed" "My Link" "$OUT/12b-list.xml"
check "list shows pinned badge" "▲ PINNED" "$OUT/12b-list.xml"
check "list shows done link text" "example.com/page?id=42" "$OUT/12b-list.xml"

# ---------- 4. duplicate detection + sensitive code clip ----------
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'https://example.com/page?utm_source=ig&id=42'" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
dump_ui 13-duplicate
check "duplicate badge seen before" "SEEN BEFORE ×2" "$OUT/13-duplicate.xml"

adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "482913" -n $PKG/.MainActivity >/dev/null 2>&1 || true
sleep 2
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
check "sensitive rank S" "RANK S" "$OUT/15-code-detail.xml"
tap_text "REVEAL CONTENT" exact || true
sleep 2
dump_ui 16-revealed
check "revealed shows code" "482913" "$OUT/16-revealed.xml"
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
check "word count shown" "WORDS: 4" "$OUT/20b-upper-top.xml"
tap_scroll "QR CODE" 3 || true
sleep 2
dump_ui 21-qr
check "qr dialog title" "QR CODE · scan to open" "$OUT/21-qr.xml"
check "qr offline note" "Made offline on this phone" "$OUT/21-qr.xml"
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
check "categories builtin heading" "BUILT-IN CATEGORIES" "$OUT/22-categories.xml"
check "categories add section" "NEW CUSTOM CATEGORY" "$OUT/22-categories.xml"
check "categories codes full" "Codes & passwords" "$OUT/22-categories.xml"
check "categories text full" "Text & notes" "$OUT/22-categories.xml"
check "categories numbers full" "Numbers & addresses" "$OUT/22-categories.xml"
type_in_field "New category name" "School" 3
sleep 1
scroll_down
sleep 1
tap_scroll "ADD CATEGORY" 4 || true
sleep 2
dump_ui 23-cat-added
check "custom category banner" "Category added: School" "$OUT/23-cat-added.xml"
check "custom category listed" "School" "$OUT/23-cat-added.xml"

tap_text "CLIPS" exact || true
sleep 2
dump_ui 23b-clips
check "custom category chip on main" "School" "$OUT/23b-clips.xml"
tap_text "My Link" exact || true
sleep 2
scroll_top
sleep 1
tap_scroll "School" 9 || true
sleep 2
dump_ui 24-assigned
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
tap_text "CLEAR" exact || true
sleep 1
type_in_field "Search clips" "vault" 3
sleep 2
dump_ui 26-egg-search
check "search egg fired" "eggs found" "$OUT/26-egg-search.xml"
check "egg overlay shown" "EGG FOUND" "$OUT/26-egg-search.xml"
tap_text "CLEAR" exact || true
sleep 1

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

# ---------- 8. activity, eggs log, backup, lock ----------
tap_text "ACTIVITY" exact || true
sleep 2
shot 28-activity 1
dump_ui 28-activity
check "activity title" "ACTIVITY" "$OUT/28-activity.xml"
check "activity log header" "Paste & usage log" "$OUT/28-activity.xml"
check "activity copied entry" "COPIED" "$OUT/28-activity.xml"
check "activity seen again entry" "SEEN AGAIN" "$OUT/28-activity.xml"

tap_text "MORE" exact || true
sleep 2
shot 29-more 1
dump_ui 29-more
check "more settings title" "SETTINGS" "$OUT/29-more.xml"
check "more lock now" "LOCK NOW" "$OUT/29-more.xml"
check "more instant lock" "Instant lock when leaving" "$OUT/29-more.xml"
check "more watcher status" "Clipboard watcher: ON" "$OUT/29-more.xml"
check "more honest note" "Android 10+" "$OUT/29-more.xml"
check "more accessibility button" "OPEN ACCESSIBILITY SETTINGS" "$OUT/29-more.xml"
check "more tile button" "QUICK SETTINGS TILE" "$OUT/29-more.xml"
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
MORE_XMLS="$OUT/29-more.xml $OUT/29b-more.xml $OUT/29c-more.xml $OUT/29d-more.xml $OUT/29e-more.xml"
check_any "more feedback toggle" "Vibration & sound on save" $MORE_XMLS
check_any "more shake toggle" "Shake to save" $MORE_XMLS
check_any "more pinned notif toggle" "Pinned clip in notifications" $MORE_XMLS
check_any "more eggs found label" "EGGS FOUND" $MORE_XMLS
check_any "more eggs log button" "EGGS LOG" $MORE_XMLS
check_any "more backup button" "ENCRYPTED BACKUP" $MORE_XMLS
check_any "more clear all" "CLEAR ALL CLIPS" $MORE_XMLS
check_any "more version" "CLIP VAULT v1.0" $MORE_XMLS

scroll_top
sleep 1
tap_scroll "EGGS LOG" 7 || true
sleep 2
shot 30-eggs 1
dump_ui 30-eggs
check "eggs log header" "EGGS" "$OUT/30-eggs.xml"
check "eggs log hint" "EGG OF THE DAY" "$OUT/30-eggs.xml"
check "eggs log locked slots" "???" "$OUT/30-eggs.xml"
check "eggs log found count" "/132" "$OUT/30-eggs.xml"
tap_text "← BACK" exact || true
sleep 2

scroll_top
sleep 1
tap_scroll "ENCRYPTED BACKUP" 8 || true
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
scroll_down
sleep 1
tap_scroll "EXPORT BACKUP" 3 || true
sleep 2
dump_ui 32-backup-done
check "backup saved text" "Saved backup:" "$OUT/32-backup-done.xml"
check "backup share button" "SHARE BACKUP" "$OUT/32-backup-done.xml"
adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/backup_ls.txt" || true
if grep -qi "clipvault-backup" "$OUT/backup_ls.txt"; then echo "backup file written: YES" >> "$OUT/checks.txt"; else echo "backup file written: NO" >> "$OUT/checks.txt"; fi
adb shell run-as $PKG sh -c 'cat files/export/*.cvault' > "$OUT/backup_file.txt" 2>/dev/null || true
check_not "backup encrypted at rest" "example.com" "$OUT/backup_file.txt"
if grep -qF '"ct"' "$OUT/backup_file.txt"; then echo "backup has ciphertext: YES" >> "$OUT/checks.txt"; else echo "backup has ciphertext: NO" >> "$OUT/checks.txt"; fi
tap_text "← BACK" exact || true
sleep 2

# lock / wrong pin / unlock
scroll_top
sleep 1
tap_scroll "LOCK NOW" 7 || true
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
type_pin "123456"
sleep 3
dump_ui 36-unlocked
check "unlocked shows clips" "My Link" "$OUT/36-unlocked.xml"

# ---------- 9. on-device storage + service checks ----------
adb shell run-as $PKG ls files 2>/dev/null | tr -d '\r' > "$OUT/files_ls.txt" || true
if grep -qx "clips.json" "$OUT/files_ls.txt"; then echo "clips.json written: YES" >> "$OUT/checks.txt"; else echo "clips.json written: NO" >> "$OUT/checks.txt"; fi
adb shell run-as $PKG cat files/clips.json > "$OUT/clips_json.txt" 2>/dev/null || true
if grep -qF "example.com" "$OUT/clips_json.txt"; then echo "clips stored on device: YES" >> "$OUT/checks.txt"; else echo "clips stored on device: NO" >> "$OUT/checks.txt"; fi
if grep -qF "Buy milk and bread" "$OUT/clips_json.txt" || grep -qF "BUY MILK AND BREAD" "$OUT/clips_json.txt"; then echo "note stored on device: YES" >> "$OUT/checks.txt"; else echo "note stored on device: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"eggs"' "$OUT/clips_json.txt" && grep -qF '"seenCount"' "$OUT/clips_json.txt"; then echo "eggs and duplicates persisted: YES" >> "$OUT/checks.txt"; else echo "eggs and duplicates persisted: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"pinHash"' "$OUT/clips_json.txt" && ! grep -qF '"123456"' "$OUT/clips_json.txt"; then echo "pin stored hashed only: YES" >> "$OUT/checks.txt"; else echo "pin stored hashed only: NO" >> "$OUT/checks.txt"; fi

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
