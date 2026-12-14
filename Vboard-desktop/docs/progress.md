# Vboard-desktop progress log (newest at bottom, max 15 lines per entry)

## 2026-12-14 - plan approved + contract corrections
- Backend truth now contract/openapi.json + backend api/v1 code (read-only).
- Fixed: agent is {text} only; stream uses box_text; added logout-all, PATCH/DELETE /me.
- Fixed: 429 shape LIMIT_EXCEEDED; refresh reuse burns session; silence threshold unverified.
- Locked: local http://127.0.0.1:8000 from settings; M1 no login; hotkey Ctrl+Alt+Space; bubble remembers spot; null action shows "Didn't catch that" 2s.
- Next: M1-1 tray only. Test: icon shows, menu works, Quit exits.

## 2026-12-14 - M1-1 tray only built
- Files: src/VboardDesktop.csproj, App.xaml(.cs), ui/TrayIcon.cs, config/AppConfig.cs.
- Tray shows Vboard icon; menu: Settings, Sign out, Quit. No window, no login yet.
- Test: run app, right-click tray, try each item, Quit must exit cleanly.
- Gaps: no icon art yet (uses system icon); Settings/Sign out are placeholders; build not run here.

## 2026-12-14 - M1-2 hotkey fake built
- Files: core/Hotkey.cs (new), App.xaml.cs, ui/TrayIcon.cs, config/AppConfig.cs.
- Ctrl+Alt+Space toggles listening/stopped via tray bubble. No mic yet.
- Test: press hotkey in Notepad, browser, WordPad. Each press flips the note.
- Gaps: hotkey fixed (changeable in M6); if in use shows one warning note.

## 2026-12-14 - M1-2 popup switched to Whisper pill
- Files: ui/HotkeyPopup.xaml(.cs) new; App.xaml.cs uses popup, not tray bubble.
- Hotkey shows dark pill center-screen with violet edge: listening/stopped.
- Test: run app, press Ctrl+Alt+Space, pill must appear middle of screen.
- Gaps: popup takes focus for now; no-focus comes with M3 bubble.

## 2026-12-14 - hotkey moved to Ctrl+Alt+J
- Reason: Space combo can get eaten; Ctrl+Alt+letter is the free zone.
- Test: run app, press Ctrl+Alt+J, pill must appear middle-screen.

## 2026-12-14 - hotkey deadlock fix + startup proof
- Fix: hotkey handler no longer waits on UI thread (was freezing presses).
- Added: pill shows Vboard running at start; tray has Test popup item.
- Test: 1) start app, pill says running. 2) tray Test popup shows pill. 3) Ctrl+Alt+J flips pill.

## 2026-12-14 - pill smaller, bottom-center above taskbar
- Smaller text and padding; sits bottom-middle above search bar, not center.
- Test: press Ctrl+Alt+J, small pill appears just above taskbar middle.
