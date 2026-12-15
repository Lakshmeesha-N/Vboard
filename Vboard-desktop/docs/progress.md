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

## 2026-12-14 - dots pill for recording look
- Pill shows moving dots while on, hides on second press. No tick/X yet.
- Test: Ctrl+Alt+J starts dots that stay; press again shows stopped.

## 2026-12-14 - pill fixed black-white wave
- Fixed 340x60 pill, black with white edge; dots wave ●/○, size never changes.
- Test: Ctrl+Alt+J shows wave bottom-center; second press shows stopped.

## 2026-12-14 - short pill with bar wave like image1
- Fixed 260x48 black pill, white bars roll in a wave. No tick/X yet.
- Test: Ctrl+Alt+J shows bars bottom-center; second press shows stopped.

## 2026-12-14 - half-size pill, calm dots plus speech spikes
- Pill now 130x24. Bars rest low like image.png, swell tall like image1 in cycles.
- Test: Ctrl+Alt+J shows small pill; watch it breathe calm then spike.

## 2026-12-14 - pill 122x22, frozen flat bars
- No fake motion. Recording shows flat low bars; real voice will move them next.

## 2026-12-14 - M1-3 real mic wired
- Files: core/Recorder.cs new (NAudio 16kHz mono); App wires start/stop; bars follow voice.
- Test: press Ctrl+Alt+J, speak, bars jump; stop shows kept seconds or too short.
- Gaps: sound stays in memory only; nothing sent anywhere yet.

## 2026-12-14 - mic switched to Windows direct (no NuGet on machine)
- NAudio dropped; WinMM waveIn recorder, same 16kHz mono shape. Zero downloads.
- Test: Ctrl+Alt+J, speak, bars jump; stop shows kept seconds.

## 2026-12-14 - NAudio back (nuget.org source added by hand)
- Recorder uses NAudio again. Quit the old app first or build locks.
- Test: build, run, Ctrl+Alt+J, speak, bars jump with voice.

## 2026-12-14 - M1-4 send plus type finished
- Files: api/BackendClient.cs new; core/Injector.cs new; App sends WAV, types reply.
- Backend http://127.0.0.1:8000 must run with AUTH_REQUIRED=false.
- Test: cursor in Notepad, Ctrl+Alt+J, speak, words appear. Clipboard kept.
- Gaps: no login yet; replace/find needs box text (M4).

## 2026-12-14 - pill 85x25, silent send
- No second pill after stop; errors only. Pill smaller, a bit taller.

## 2026-12-14 - one-tap retry, no loops
- Send fail shows Retry pill that stays; click resends once; fail again shows Failed.
- Other notes (too short, limit, too long) stay one-shot.

## 2026-12-14 - live stream plus HTTP backup
- Files: api/StreamClient.cs new; Recorder gives live pieces; App streams, falls back.
- Contract note: openapi.json has no stream path; shape from backend stream.py.
- Test: backend on, cursor in Notepad, talk 3s, stop, words appear either road.

## 2026-12-14 - taller wave bars (max 18)

## 2026-12-14 - first-run tip once
- Files: core/FirstRunTip.cs new; App shows tip first launch only.
- Test: delete %AppData%/Vboard/tip_seen, run, tip shows; run again, "Vboard running".
