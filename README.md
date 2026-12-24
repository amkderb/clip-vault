# Clip Vault

Everything you copy, kept forever. A Solo Leveling "System" themed clipboard vault for Android.

- Auto-saves copied text, links, codes and images (foreground clipboard watcher + capture on open + optional accessibility helper + share-to-vault + Quick Settings tile + shake to save)
- Auto categories with E->S ranks: Links, Codes & passwords, Images, Text & notes, Numbers & addresses (with IBANs), Contacts (emails), plus custom colour categories, recolourable built-in categories, tags and folders
- Favorites, pins, custom names, search, sort (newest / oldest / A-Z / most used), one-tap copy back, share, append, clean links, text tools, QR maker and QR scan, auto-delete timers, sensitive masking, hidden clips with a secret PIN, "Seen before" duplicates
- Select mode (long-press a clip): select all, bulk favourite / pin / hide / move / share / delete, and MERGE two or more text clips into one
- Clip reminders (1 hour, 3 hours, tomorrow 9:00) with a notification and COPY action; tap the reminder to open the clip
- Plain exports: CSV and TXT for spreadsheets and notes, plus the encrypted AES-256-GCM backup export/import
- Four Solo Leveling palettes: SYSTEM (cyan), MONARCH (gold), SHADOW (violet), CRIMSON (red)
- Lock delay after leaving (instant / 15s / 30s / 1 min), PIN + fingerprint lock, recovery code shown once at setup
- Image clips: thumbnails in the list, big preview in the clip with pinch-zoom and drag
- Smart actions: clean/open link, dial, WhatsApp, SMS, email, open address in maps, QR maker, QR scan in images, append clipboard
- Home-screen widgets: the 3-clip list (with COPY PINNED) and a 1-clip mini, both resizable; Quick Settings tile, static shortcuts, pinned clip in the notification shade, quick note from the notification
- 172 hidden easter eggs with one daily hint and a log in settings
- No internet permission, no account, no Google Play, phone only

Package `com.ace.clipvault`, Kotlin + Compose Material3, minSdk 26, targetSdk 35.

## Version 1.7
- Smart folders: save the current view (search + category/filter + date range) as a named folder chip on the clip list; remove them in Stats
- Quick snippet templates: Settings > VAULT TOOLS > SNIPPETS stores reusable text; open any text clip and tap a snippet chip under SNIPPETS to append it
- Encrypted zip export: the full zip bundle (clips and image files) locked with a password as a .cvzip, and import it back with the same password
- Zip import choice: MERGE (default) adds to the vault, REPLACE clears the vault first (old clips go to Trash)
- Similar-image duplicates: SIMILAR in the duplicate finder now groups near-identical images by perceptual hash (small visual differences still count as copies)
- Auto-lock when idle: OFF / 1 / 5 / 15 minutes with no taps locks the vault; lock-after-leaving gains 5 MIN and 15 MIN options
- Settings backup JSON: export and import your settings (theme, lock options, haptics, auto-tag rules, snippets, smart folders, categories) with no clips and no PINs
- Separate Haptics and Sound switches
- Stats gains a TOP CATEGORIES chart (top five by share %)
- Direct-share target: Clip Vault offers "Save to Clip Vault" straight from the Android share sheet chooser on phones that support direct share
- 8 new hidden eggs (172 total)

## Version 1.6
- Fixed a leak: a sensitive (masked) clip no longer shows its raw text in the EDIT TEXT box before REVEAL; the EDIT TEXT card and the TEXT TOOLS card stay hidden while the clip is still masked
- While a clip is masked, COPY, SHARE, QR CODE and EXPORT .TXT wait for REVEAL (they answer "Reveal the clip first"), so nothing shows or leaves the clip before you reveal it
- Tap REVEAL CONTENT and the edit box, text tools and all actions come back straight away

## Version 1.5
- Edit a clip's text inside the vault: EDIT TEXT card on the clip screen with SAVE TEXT and RESET, keeping the clip's name, tags, label and history
- SQUASH text tool: strips line breaks and extra spaces, turning messy copied text into one clean line (alongside UPPER, lower, TRIM and NO LINE BREAKS)
- Auto-tag rules: Settings > VAULT TOOLS > AUTO-TAG; when a new clip contains a keyword it gets the tag automatically (rule list with REMOVE)
- Saved searches: tap SAVE next to the search box to keep a search as a gold chip on the clip list; clear them in Stats
- TIMELINE screen (Settings > VAULT TOOLS): the whole vault in time order, grouped by day (TODAY / YESTERDAY / date) with times and tags
- PIN lockout: 5 wrong PINs pause PIN entry for 30 seconds (persisted, countdown shown); a recovery-code reset clears it
- Backup reminder interval: 7 / 14 / 30 days chips in Settings > BACKUP & DATA
- Stats: LAST 7 DAYS card with a clips-per-day bar chart and average per day
- Share several text clips as separate texts through the Android share sheet (SEND_MULTIPLE)
- 8 new hidden eggs (164 total)

## Version 1.4
- Clipboard auto-clear: after you copy a clip back out, the phone clipboard wipes itself after OFF / 15 SEC / 60 SEC (Settings > FEEDBACK), with a live alarm so it works even if the app was closed
- Text size setting (SMALL / NORMAL / LARGE) for the clip list and the clip screen, plus a COMPACT cards mode that shows one line per clip
- Image quality setting (SMALL / NORMAL / SHARP) controls the max size and JPEG quality of saved image clips
- Duplicate finder gains SIMILAR mode: ignores capitals, spaces, punctuation and link tracking params so near-copies group together (EXACT stays the default)
- Trash screen search field, and a NO MATCHES state
- Full .zip bundle export (all clips plus their image files and categories in one file) and import from a .zip bundle, for moving to a new phone
- Encrypted backup can be written straight into a folder you pick (Downloads, Drive folder) via the system folder picker
- 6 new hidden eggs (156 total)

## Version 1.3
- Smart detection: emails land in a new Contacts category (rank A), IBANs land in Numbers instead of Codes
- Share several images at once to Clip Vault (SEND_MULTIPLE), not only one
- Date filter gains CUSTOM with FROM / TO date pickers and RESET; the filter uses the whole chosen day
- Trash + undo: deleting a clip (one, many, or CLEAR ALL) moves it to Trash for 30 days, an UNDO bar stays for 12 seconds, and Settings > VAULT TOOLS > TRASH lists, restores or purges clips
- Undo for recent searches: CLEAR RECENT keeps the list behind an UNDO CLEAR chip
- Bulk tag editing in select mode: TAG opens a field, ADD TAG / REMOVE TAG on every selected clip
- Per-category colour: COLOUR on any built-in or custom category card sets its colour (kept in settings)
- Export a single clip as a .txt file and share it from the clip screen (EXPORT .TXT)
- Backup reminder: a card on the clip list when there has been no encrypted backup for 14 days (or never), switchable in Settings
- Stats: capture streak (current + best), active days, trash count
- Hidden clips stay hidden: never on the home-screen widgets, never in plain CSV/TXT exports or the most-used line while the hidden PIN is locked
- Accessibility helper onboarding: live "Accessibility helper: ON/OFF" status and a 4-step guide in Settings
- Widget installs in two sizes: the resizable 3-clip list and the new 1-clip mini widget
- 6 new hidden eggs (150 total)
- Left out on purpose: offline OCR of copied images needs a large Google text-recognition library (bigger than the whole app), so it stays out for now

## Version 1.2
- Recent searches: the last 8 searches show as chips under the search box; tap one to search again, CLEAR RECENT wipes them (also in Stats)
- Colour labels: give any clip one of 8 colours (or none); a colour dot shows on the card, and the label name shows in the clip
- Date filter chip on the main list: ANY / TODAY / 7 DAYS / 30 DAYS
- Stats screen (Settings > VAULT TOOLS > STATS): totals, category breakdown bars, most used clip, oldest/newest clip, last backup time, recent searches, eggs
- Duplicate finder (Settings > VAULT TOOLS > DUPLICATES): groups copies of the same clip and lets you keep one and remove the rest
- Last backup time recorded and shown in Stats
- 5 new hidden eggs (144 total)

## Version 1.1
- Fix: the recovery code screen now stays on screen after the PIN is confirmed so the code can actually be saved
- Fix: tapping or long-pressing the daily hint card now washes the hint eggs
- Select mode, merge, bulk actions, CSV/TXT export, reminders, themes, lock delay, image zoom/thumbnails, hidden PIN prompt from the HIDDEN chip, category share, smart actions, quick note in the notification, widget copy-pinned button
