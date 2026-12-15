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

## 2026-12-14 - live stream plus HTTP backup
- Files: api/StreamClient.cs new; Recorder gives live pieces; App streams, falls back.
- Contract note: openapi.json has no stream path; shape from backend stream.py.
- Test: backend on, cursor in Notepad, talk 3s, stop, words appear either road.

## 2026-12-14 - taller wave bars (max 18)

## 2026-12-14 - first-run tip once
- Files: core/FirstRunTip.cs new; App shows tip first launch only.
- Test: delete %AppData%/Vboard/tip_seen, run, tip shows; run again, "Vboard running".

## 2026-12-15 - W1 voice button wired
- Files: App.xaml.cs (shared ToggleVoice, bubble mirrors pill states), ui/BubbleWindow.xaml.cs (VoiceClicked).
- Voice button = hotkey: press start, press stop, text typed at cursor. No duplicated record/send code.
- Bubble: listening pulse, sending spin, 2s notes; pill keeps wave + Retry exactly as before.
- Test: Notepad, click Voice, speak, click Voice, words appear; silent speech shows note 2s.
- Gaps: cleanup button dead until W2; states visible only after build.

## 2026-12-15 - record pill replaces bottom pill
- Files: ui/RecordPill.xaml(.cs) new; App.xaml.cs rewired; ui/TrayIcon.cs (Test item gone); config (Retry 10s).
- Recording now happens where the bubble was: X cancels silently, check sends like second hotkey press.
- Sending, Retry (auto-hides after 10s, drops audio), and short notes all show in the same spot; then bubble returns.
- Old HotkeyPopup files must be deleted by hand (no shell here); build after deleting.
- Test: drag bubble, hotkey, pill sits on bubble spot; X silent; check sends; backend off shows Retry 10s.
- Gaps: AppConfig wave consts idle; tray has no bubble-hide toggle yet (logic respects it anyway).

## 2026-12-15 - unified record pill restyle
- Files: ui/RecordPill.xaml(.cs) rebuilt; config holds every pill size/color, no magic numbers.
- One translucent 160x44 pill: dotted white waveform left, gray X + white check grouped right (4px gap).
- Dots grow with the voice; sending shows a small spinner; notes + 10s Retry keep X/check visible.
- Test: dark + light windows (shadow readable); 100/125/150% scaling crisp; tooltips Cancel/Done.
- Gaps: none; behavior untouched by design.

## 2026-12-15 - lively dots plus instant send feedback
- Files: ui/RecordPill.xaml.cs (brighter dot mapping), App.xaml.cs (spinner the moment Done is hit).
- Dots now answer quiet voices too; the wave swaps for the spinner the instant recording stops.
- Test: speak softly, dots still dance; hit Done, spinner shows at once, words follow.
- Gaps: none; loudness scale still assumed 0..1 from the recorder.

## 2026-12-15 - clipboard fallback when typing fails
- Files: core/Injector.cs (CopyText keeps text put), App.xaml.cs (fallback branch), config (CopiedNote).
- If the paste step fails, the text stays in the clipboard and the pill says "Copied to clipboard."
- Test: stop the paste (no focused field), speak, stop, see the note, Ctrl+V somewhere yourself.
- Gaps: silent drops (keys sent nowhere) can't be detected; success path restores clipboard as before.

## 2026-12-15 - wave follows real audio over time
- Files: ui/RecordPill.xaml.cs (history buffer + RenderWave, fake sine removed).
- Each dot column now shows a recent loudness slice, scrolling with time; silence rests as one dim dot.
- Test: speak in bursts, watch the shape follow your voice; stop mid-word, tail freezes honestly.
- Gaps: none; 50/50 smoothing keeps it clean without lag.

## 2026-12-15 - clipboard always keeps the result
- Files: core/Injector.cs (no more restore; result stays put), App already had the fallback note.
- Every voice result now stays in the clipboard, so paste-anywhere works with or without a cursor.
- Trade-off: dictation replaces the old clipboard content; success path no longer restores it.
- Test: dictate with no field focused, Ctrl+V anywhere, your words appear.
- Gaps: W2 selection-replace must handle its own clipboard care later.

## 2026-12-15 - spinner waits 0.3s so fast results never flicker
- Files: ui/RecordPill.xaml.cs (StartBusyDelay/StopAll), App.xaml.cs (delay on stop + retry), config (BusyDelayMs).
- The spinner now appears 0.3s after Done; any faster result cancels it before it shows.
- Test: quick "hi" shows words with no spinner flash; long sentence shows spinner at 0.3s sharp.
- Gaps: none.

## 2026-12-15 - M2 Step 1 auth foundation (wallet, no UI yet)
- New: config/AuthConfig.cs (vault names, keys), config/BackendOptions.cs (URL + client ID from settings.json),
  core/DeviceIdentity.cs (stable device_id file, was fresh Guid each launch), api/AuthStore.cs (Credential Manager only).
- Wiring: App loads stable device_id at start; BackendClient/StreamClient read URL from settings. No visible change.
- Self-review: struct offsets match native CREDENTIALW (80 bytes); CredFree always runs; blobs zeroed before free;
  fixed CredDeleteW wrongly binding ANSI. Managed string copies unavoidable, documented in code.
- NOT BUILT here (shell blocked twice); builder must run dotnet build before testing.
- Test: run twice, device_id file identical; bad-port settings.json still gives "Could not reach backend." only.
- Gaps: sign-in (Step 2), Account window (Step 3), Bearer on calls + gate (Step 4).

## 2026-12-15 - M2 Step 2+3 sign-in plus Account window (build needs your run)
- New: core/GoogleSignIn.cs (browser, 127.0.0.1 random port, PKCE, state check, optional ClientSecret
  from settings only), api/AuthClient.cs (google/refresh/logout/me), api/AuthSession.cs (single-flight
  refresh), api/MeModels.cs (me JSON to display lines), ui/AccountWindow.xaml(.cs) (bubble styling).
- Wiring: tray "Sign out" is now "Account"; App owns session + window; BackendOptions defaults your
  Desktop client ID, secret stays empty unless you paste it in settings.json.
- Fix: MeView made public (CS0051: public window method cannot take an internal type).
- Shell blocked from here, so YOU run: quit app, dotnet build src/VboardDesktop/VboardDesktop.csproj.
- Test: tray Account, sign in via browser, name/usage shows; restart keeps you signed in; sign out clears.
- Gaps: Bearer on voice/cleanup + gate (Step 4); secret only needed if Google rejects secret-less exchange.

## 2026-12-15 - Account window is voice-only
- Laptop app dropped the Clean up button (other session), so the Account window drops it too.
- Removed: MeView.CleanupLine + its parse block, the CleanupText row in XAML, its assignment.
- Window now shows only: name, email, plan, words-used line ("X of Y words · resets <date>"), day streak.
- Needs your build (shell blocked here): quit app, dotnet build src/VboardDesktop/VboardDesktop.csproj.
- Test: tray Account, sign in, window shows no cleanup line; restart keeps you signed in.

## 2026-12-15 - speak with selection (selection rides along as context)
- New: core/Selection.cs (Read/Replace via clipboard borrow-and-return, ReplaceNth pure edit,
  ReadPreviousWord grabs the word before the cursor and puts the cursor exactly back,
  terminals skipped by foreground process name), api/VoiceResult.cs (shared action/find/which read).
- Wiring: App captures selection at record start (mic already running, queued audio kept),
  sends it as context_text/box_text; reply replaces selection (replace edits the found part inside),
  no selection goes to cursor as today with last-word context; over 10,000 chars sends nothing.
- Same build command (shell blocked here): quit app, dotnet build src/VboardDesktop/VboardDesktop.csproj.
- Test: select text in Notepad, speak, exact span replaced; Ctrl+Z brings original back in one step;
  cursor in empty box still dictates; over-long selection behaves like no selection.
- Gaps: bearer on voice calls not built (your call); terminals skip selection tricks entirely.

## 2026-12-15 - Step 1 Welcome window (hosted signs in, local skips)
- New: ui/WelcomeWindow.xaml(.cs) (small centered card, big Sign in with Google, view only).
- Wiring: App shows Welcome only when backend URL is hosted AND no saved session; local
  127.0.0.1/localhost goes straight to bubble as today; bubble appears after sign-in.
- Build: you ran dotnet build, 0 errors (4 old warnings). No test project in repo, none added.
- Test: hosted URL + signed out shows Welcome; sign in closes it, bubble appears; local skips it.
- Gaps: setup hello (Step 2), tray Sleep/Hide (Step 3), voice login gate (Step 4) untouched.
