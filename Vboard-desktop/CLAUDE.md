# Vboard-desktop

Windows voice-to-text app for Vboard ("Speak how you think. Type how you want."). A tray app with a floating bubble (Voice, Clean up) and a voice hotkey. It talks to the existing Vboard backend. Sibling repos: `../Vboard-android`, `../Vboard_backend`. Do not edit them from here.

## How to work (read first)
- Owner: solo founder, not a desktop expert. Explain with plain words and short analogies. Keep answers short.
- Plan first, no code, then stop for approval. One feature at a time. Stop after each feature for a manual test.
- Do not add files, features, dependencies or steps that were not approved. Ask first.
- No git branch. Never commit unless told.
- Never invent facts about the code or the backend. If unsure, read the file or say "unverified".
- Never log or print keys, tokens, audio or text (lengths and counts only).

## What we build
- Hotkey (default Ctrl+Alt+Space, changeable; press to start, press to stop) or bubble Voice button: record, send to backend, insert text where the cursor is.
- Clean up: select text, click the bubble button, selection is replaced with the cleaned text.
- Later: nothing selected means clean the whole box (max 10,000 characters; above that show "Text too long. Select a part to clean up.").
- Bubble must be a no-focus, always-on-top window, so clicking it does not steal focus from the text box. Test this first (unverified). Remembers last spot; first start bottom-right.
- If backend returns action null, show small "Didn't catch that" for 2 seconds.
- Restore the user's clipboard after any copy/paste trick.
- Windows only for now.
- Local backend default http://127.0.0.1:8000 from settings, never hardcoded. M1 runs without login (local AUTH_REQUIRED=false).
- No secrets in the app. Provider keys live only on the backend.
- Unverified: silence RMS threshold differs between old config (5.0) and AudioSettings (20.0); backend owner must confirm which settings object is live.

## Backend contract (verified in contract/openapi.json + ../Vboard_backend/app/api/v1/*.py)
- `POST /v1/auth/google` (id_token, device_id?, app_version?) -> {access_token, refresh_token, expires_in, user}. `POST /v1/auth/refresh` (refresh_token, device_id?) -> same pair; old token revoked, reuse burns the session (401, sign in again). `POST /v1/auth/logout` (device_id?) + Bearer -> 204. Also `POST /v1/auth/logout-all`, `PATCH /v1/me` (name), `DELETE /v1/me`, `GET /v1/me` -> {user, plan, voice{words_used,words_limit,resets_at}, cleanup{used,limit}, streak_days}.
- `POST /v1/process` (multipart WAV: mono 16-bit, 16 or 24 kHz, 0.3-60 s, max 5 MB; fields languages?, context_text?, device_id?, app?). Response: `{action:{action,text,find,which}|null, note}`. device_id regex `^[a-zA-Z0-9_-]{1,64}$`.
- `POST /v1/agent` is cleanup only: request {content (max 10000), languages?, device_id?, app?} -> response {text} only. No used_search/rounds/note fields today. Empty content -> 422.
- `WS /v1/stream` (not in openapi.json; from stream.py): start {type:start, device_id, box_text (not context_text), languages?, app?}, binary 16-bit PCM ~100 ms chunks, end {type:end}. Final: `{type:final, action, note, cut}` (no transcript field). Partial frames are display-only.
- Auth: `Authorization: Bearer <access token>` (15 min) plus rotating refresh token (30 days). 401 means refresh or sign in again. 429 quota shape is `{"error":{"code":"LIMIT_EXCEEDED","message":"..."}}`. Stream close codes: 4400, 4408, 4429, 4502.
- Desktop Google sign-in: system browser plus a loopback redirect. The backend must accept a Desktop client ID (today it checks a single GOOGLE_CLIENT_ID audience; needs list). Plan this before building.
- No secrets in the app. Provider keys live only on the backend.
- Unverified: silence RMS threshold differs between old config (5.0) and AudioSettings (20.0); backend owner must confirm which settings object is live.

## Code rules (clean, production-ready)
- Small files, one job each. Reusable components, no copy-paste.
- Layers: `ui/` (views only), `core/` (hotkey, recorder, injector, clipboard guard), `api/` (backend client, auth, streaming), `config/` (settings, constants).
- Logic that can be pure stays pure and unit-tested. Platform calls (hotkeys, mic, key injection) sit behind small interfaces.
- No magic numbers or URLs in code; put them in `config/`.
- Every error shown to the user is a short plain sentence. Never crash silently.
- Secure token storage (Windows credential store). Never plain text files.
- Follow the language and toolkit chosen in the approved plan. Do not switch without asking.
## security 
C:\Users\laksh\Desktop\Vboard\Vboard-desktop\.claude\agents\security-fixer.md  run this gent when evr needed the sub agnet
## Docs
- `docs/progress.md` is the single running log. After each finished feature, append at most 15 lines: date, what was built, files touched, what to test, known gaps. Newest at the bottom.
- Keep the roadmap below current. Tick items as they finish.
- Keep this file short. Move detail to `docs/`.

## Roadmap
- [x] M0: plan (stack, project layout, sign-in approach, no-focus bubble test)
- [ ] M1-1 (now): tray app only - icon + Settings, Sign out, Quit
- [ ] M1 rest: hotkey, record, send, insert text (skeleton)
- [ ] M2: Google sign-in and token refresh
- [ ] M3: floating bubble (Voice, Clean up)
- [ ] M4: clean up selected text
- [ ] M5: settings (hotkey, languages), usage from `/v1/me`, limit messages
- [ ] M7: installer (.exe), signing certificate, auto-update
-- [ ] M6: clean whole box with the size cap
