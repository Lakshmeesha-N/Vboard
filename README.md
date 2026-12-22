# Vboard

> Speak how you think. Type how you want.

Vboard is an Android voice keyboard (Kotlin `InputMethodService`) with a FastAPI backend. Built for people who think in Kannada, Hindi, Tamil, or Telugu—often mixed with English—it turns natural speech into clean English or native-script text in any app and provides one-tap text cleanup.

---

## See it in action

| Idle keyboard (voice + AI cleanup ring) | Recording pill (tap check mark to send) |
|---|---|
| ![Vboard idle keyboard in Gmail](docs/images/image.png) | ![Recording pill with live waveform](docs/images/image1.png) |

| Before: raw transcript in the box | After: one tap on the cleanup ring |
|---|---|
| ![Raw voice transcript before cleanup](docs/images/before_circle.png) | ![Cleaned text after cleanup](docs/images/after_circle.png) |

| Earlier prototype in WhatsApp (query) | Earlier prototype in WhatsApp (reply) |
|---|---|
| ![Earlier @agent query in WhatsApp](docs/images/image2.png) | ![Earlier @agent reply in WhatsApp](docs/images/image3.png) |

> Note: `POST /v1/agent` currently runs text cleanup, formatting, and explicit edit/translation commands only; the `@agent` generative/search workflow shown in the two WhatsApp prototype screenshots above is not active in the current codebase.

**Small floating mode:** collapses the keyboard into a draggable pill—vertical or horizontal—with mic, keyboard-restore, and repeat-backspace controls.

![Small mode pills and back-to-full-keyboard navigation](docs/images/docs/images/small-mode.png)

**Windows desktop client:** floating voice-dictation pill for Windows (`Vboard-desktop`).

![Vboard Windows desktop floating mic pill](docs/images/docs/images/desktop.png)

---

## Why Vboard exists

Millions of people think in Kannada, Hindi, Tamil, Telugu, or code-mixed English (Kanglish, Hinglish), yet most mobile keyboards and AI tools expect clean English input first. Vboard removes that friction directly inside the system keyboard:

- **Your voice, your language, your text box**: Speak naturally in Indian languages, English, or code-mixed speech. The backend transcribes the audio and applies grammar, punctuation, script formatting, and edit actions directly in the active app.
- **One-tap cleanup**: Tap the top-bar AI ring button to fix grammar, punctuation, formatting, or explicit translation/edit requests on existing text without switching apps.
- **Works in every app**: As a standard Android `InputMethodService`, Vboard works across messaging, email, browsers, and notes.

---

## Features

### Android Keyboard (`Vboard-android/`)

- **Streaming voice typing**: Captures 16 kHz mono 16-bit PCM audio in memory (`Recorder.kt`) and streams chunks to the backend over WebSocket (`WS /v1/stream`) via `VoiceStreamRunner`, with automatic single-retry fallback to `POST /v1/process` if the stream fails.
- **One-tap text cleanup**: Sends the current text box to `POST /v1/agent` to fix grammar, punctuation, list/number formatting, and explicit edit/translation commands, with one-level Undo.
- **Ordered multilingual selection**: Lets users pick and reorder 1–5 languages (including Kannada, Hindi, Tamil, Telugu, English, and 18 other Indian languages in `LanguageList.kt`) and sends them as an ordered comma-separated list from the phone.
- **On-device word suggestions**: Suggests English words from a bundled local dictionary (`words_en.txt`, 20,000 entries) with initial-capitalization preservation on tap.
- **Small floating mode**: Draggable floating pill (`MinimizeModeView`) with vertical and horizontal orientations, live waveform recording bar, backspace repeat, and one-tap restore.
- **In-memory clipboard**: Captures copies in RAM only (`ClipboardStore`, up to 20 entries x 500 characters), shows a temporary suggestion-strip chip for fresh copies, and provides a 2-column card grid (`ClipboardGridView`) with per-item delete and clear-all controls.
- **Emoji panel with recents**: Scrollable categorized emoji grid (`EmojiGridView`) with section tabs and persistent recent emojis (`EmojiRecents`).

### Backend (`Vboard_backend/`)

> Summary only; endpoint contracts and scripts live in [`Vboard_backend/README.md`](Vboard_backend/README.md).

- **FastAPI + Postgres**: Exposes `/v1/stream`, `/v1/process`, `/v1/agent`, `/v1/auth/*`, and `/v1/me`, backed by SQLAlchemy and Alembic migrations (`alembic/versions/0001_accounts_usage.py`) for Postgres (such as Neon).
- **Accounts and quotas**: Supports Google ID-token sign-in (`POST /v1/auth/google`), short-lived HMAC JWT access tokens, rotating SHA-256 hashed refresh tokens, and per-user weekly word and cleanup limits (`AUTH_REQUIRED=true`).
- **Speech-to-text and LLM editing**: Supports Sarvam (`saaras:v2` REST and realtime WebSocket), Meta (`muse-voice-transcribe-1.0`), and OpenAI Whisper (`whisper-1`) for transcription, followed by an LLM editing step (Meta Spark, OpenAI, Groq, or Google Gemini) that cleans transcripts and returns structured `insert` or `rewrite` actions.

---

## How it works

```
Phone (Android IME) ──▶ Backend (FastAPI) ──▶ Speech-to-Text ──▶ LLM Cleanup/Edit ──▶ Text Inserted
  WS /v1/stream         Auth, quota &         Sarvam / Meta /     Structured JSON       InputConnection
  (or POST /v1/process) audio guardrails      Whisper             action or cleanup     + in-memory Undo
```

1. **Phone**: Records 16 kHz mono 16-bit PCM audio in RAM and streams chunks over `WS /v1/stream` (or falls back to `POST /v1/process` with an in-memory WAV), along with the ordered language list and text-box context.
2. **Backend**: Validates `device_id`, context length (<= 10,000 chars), auth/weekly quota (when `AUTH_REQUIRED=true`), and audio guardrails (0.3–60 s, <= 5 MB, silence RMS check).
3. **Speech-to-text**: Transcribes audio with the configured STT provider (Sarvam realtime WebSocket for streaming; Sarvam, Meta, or OpenAI Whisper for HTTP).
4. **LLM**: Cleans grammar, punctuation, and mixed-script formatting, then returns a structured `insert` or `rewrite` action (or cleaned text on `/v1/agent`).
5. **Text inserted**: The keyboard applies the edit via `InputConnection` and retains the previous text in memory for Undo.

### API endpoints (summary)

| Endpoint | Input | What it does | Output |
|---|---|---|---|
| `WS /v1/stream` | JSON `start` frame + 16 kHz PCM binary chunks + `end` frame | Streams audio to Sarvam realtime STT, runs audio guardrails + LLM action | `partial` frames (ignored by IME), `final` `{action, note, cut}` |
| `POST /v1/process` | Multipart `audio` (WAV) + `languages` + `context_text` + `device_id` + optional `app` | Audio guardrail -> STT -> LLM edit action | `{action, note}` |
| `POST /v1/agent` | JSON `{content, languages?, device_id?, app?}` | Grammar, punctuation, script formatting, and explicit edit/translate cleanup | `{text}` |
| `POST /v1/auth/*` | Google ID token / refresh token + `device_id` | Sign-in (`/google`), token rotation (`/refresh`), revoke (`/logout`, `/logout-all`) | Access + refresh tokens (`204` on logout) |
| `GET/PATCH/DELETE /v1/me` | Bearer access JWT | Weekly voice/cleanup usage snapshot, streak, display-name update, soft-delete | Account & quota summary |

---

## Project structure

```
Vboard/
├── README.md
├── Dockerfile
├── docker-compose.yml
├── docs/
│   ├── architecture-as-built.md          # Backend architecture notes
│   ├── commands.md                       # CLI eval & voice-test command reference
│   └── images/                           # README screenshots
├── Vboard_backend/
│   ├── pyproject.toml                    # Dependencies, ruff, pytest, CLI script entrypoints
│   ├── alembic.ini
│   ├── alembic/versions/                 # Postgres schema migrations (0001_accounts_usage.py)
│   ├── app/
│   │   ├── main.py                       # FastAPI app, lifespan clients, /v1 router mounts
│   │   ├── api/v1/                       # stream.py, process.py, agent.py, auth.py, me.py
│   │   ├── core/                         # config/, audio.py, validators.py, exceptions.py
│   │   ├── db/                           # models.py, session.py, health.py
│   │   ├── prompts/                      # voice_system.md, text_system.md
│   │   ├── providers/                    # factory.py, stt/{sarvam,meta,openai_whisper}, llm/{openai_compatible,gemini}
│   │   ├── schemas/                      # actions.py, process.py, agent.py, auth.py, me.py
│   │   └── services/                     # pipeline.py, stt_service.py, action_service.py, agent_service.py, auth_service.py, usage_service.py
│   ├── scripts/                          # eval_audio.py, eval_endpoint.py, eval_llm.py, voice_test.py
│   └── tests/                            # Async pytest suite
├── Vboard-android/
│   ├── README.md                         # Android dependencies, word-list attribution
│   ├── app/build.gradle.kts              # minSdk 24, compileSdk 37, Java 11
│   └── app/src/main/java/app/vboard/
│       ├── KeyboardService.kt            # InputMethodService orchestrator
│       ├── KeyboardView.kt, KeyLayouts.kt, TopBarView.kt
│       ├── MinimizeModeView.kt, ClipboardGridView.kt, EmojiGridView.kt
│       ├── Recorder.kt, WavBuilder.kt, BackendClient.kt, ActionApplier.kt
│       ├── voice/                        # VoiceStreamRunner.kt, StreamClient.kt, StreamMessages.kt
│       ├── suggest/                      # SuggestionController.kt, Suggester.kt, WordListLoader.kt
│       └── settings/                     # WelcomeActivity, MainActivity, TourActivity, HomeActivity, AuthStore, TokenProvider, LanguageList
└── Vboard-desktop/                       # Desktop client
```

---

## Setup

### Requirements

- **Backend**: Python 3.10+, Postgres database (e.g., Neon) if `AUTH_REQUIRED=true`, and API credentials for your chosen STT/LLM providers (`SARVAM_API_KEY`, `META_API_KEY`, `OPENAI_API_KEY`, `GEMINI_API_KEY`, or `GROQ_API_KEY`).
- **Android**: JDK 11+, Android SDK (`minSdk = 24`, `compileSdk = 37`), and `adb` for testing on a physical device over USB.

### 1. Run the backend

```bash
cd Vboard_backend
pip install -e .
cp .env.example .env   # set provider keys (and DATABASE_URL, JWT_SECRET, GOOGLE_CLIENT_ID if auth is enabled)
alembic upgrade head   # when DATABASE_URL is configured
python -m uvicorn app.main:app
```

Alternatively, run via Docker Compose from the repository root (see [`docker-compose.yml`](docker-compose.yml)):

```bash
docker compose up --build
```

Run backend tests:

```bash
cd Vboard_backend
pytest -v
```

### 2. Build and install the Android APK

If using Google Sign-In, set `GOOGLE_WEB_CLIENT_ID=<your-web-client-id>` in `Vboard-android/local.properties`.

```powershell
cd Vboard-android
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat installDebug
```

### 3. Local testing over USB

Forward the device port to your local backend:

```bash
adb reverse tcp:8000 tcp:8000
```

In the Android app's debug settings, set the backend URL to `http://127.0.0.1:8000` (cleartext HTTP is permitted in debug builds), then enable Vboard in Android's system keyboard settings.

### 4. Evaluation and mic testing scripts

After `pip install -e .` in `Vboard_backend/` (see [`docs/commands.md`](docs/commands.md)):

```bash
eval-audio       # STT WER/CER and latency against eval/metadata.csv
eval-endpoint    # End-to-end latency against a running /v1/process server
eval-llm         # LLM edit-action accuracy against eval/texttest.csv
voice-test       # Push-to-talk laptop mic tester (requires .[devtools])
```

---

## Privacy

- **Audio**: Recorded strictly in RAM on the device and zeroed after upload or cancellation. Audio is never written to disk and is never stored or logged by the backend.
- **Transcripts and text**: Neither transcripts nor text-box contents are stored in the database or written to server logs (logs record numeric metrics and reason codes only).
- **Password fields**: Voice input, AI cleanup, word suggestions, and clipboard capture are disabled when the active field is a password or PIN input.
- **Clipboard**: History is held only in memory inside the keyboard service (`ClipboardStore`), cleared when the service is destroyed, and never uploaded or logged.
- **What is stored**: When accounts are enabled, Postgres stores user profile fields (`public_id`, Google `sub`, email, name, plan), device metadata (`device_id`, app version, `last_seen`), SHA-256 hashes of refresh tokens, and daily numeric usage counts (`words`, `audio_seconds`, `cleanups`, `cleanup_chars`). On the device, `SharedPreferences` stores settings (languages, device UUID, backend URL, pill state, and recent emojis), and the refresh token is encrypted using Android Keystore.

---

## Roadmap

The following items are **planned**:

- **Android quota/limit UI and auth rollout**: Surface weekly usage/rate-limit messages (`429`) directly in the Android keyboard UI alongside full Google sign-in and Bearer token rollout. (Google sign-in screens, Keystore token storage, and Bearer headers exist in `Vboard-android`, while keyboard-level limit messaging is still pending.)
- **iPhone (iOS) app**: Planned for later, as iOS keyboard extensions cannot record from the microphone directly.

---

## License

Vboard is licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE) (`PolyForm-Noncommercial-1.0.0`) — permitted for personal and noncommercial use only; commercial use is not permitted without separate written permission from the author.

Required Notice: Copyright 2026 Lakshmeesha-N (https://github.com/Lakshmeesha-N/Vboard)
