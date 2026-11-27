"""
app/providers/stt_languages.py

Static per-provider STT language support map.

- .env only holds which providers are enabled (e.g. STT_PROVIDERS=meta,sarvam).
- This file holds WHAT each provider supports. No per-request I/O, import-time
  constant, so routing is a fast set lookup.
- Keys are lowercase canonical names AND Sarvam region codes so both
  "english" and "en-in" match. Routing uses left-to-right language order
  (rank 1, 2, 3...) from the frontend list.
"""

# Sarvam Saaras v2 — 23 entries = 22 Indian languages + English (user-supplied).
SARVAM_LANGUAGES: frozenset[str] = frozenset(
    {
        "english",
        "en-in",
        "hindi",
        "hi-in",
        "assamese",
        "as-in",
        "bengali",
        "bn-in",
        "bodo",
        "brx-in",
        "dogri",
        "doi-in",
        "gujarati",
        "gu-in",
        "kannada",
        "kn-in",
        "kashmiri",
        "ks-in",
        "konkani",
        "kok-in",
        "maithili",
        "mai-in",
        "malayalam",
        "ml-in",
        "manipuri",
        "mni-in",
        "marathi",
        "mr-in",
        "nepali",
        "ne-in",
        "odia",
        "od-in",
        "punjabi",
        "pa-in",
        "sanskrit",
        "sa-in",
        "santali",
        "sat-in",
        "sindhi",
        "sd-in",
        "tamil",
        "ta-in",
        "telugu",
        "te-in",
        "urdu",
        "ur-in",
    }
)

# Meta Muse transcribe — disjoint best-19 only (no Indian overlap).
# Sarvam owns the Indian overlap; single-provider mode still passes through.
META_LANGUAGES: frozenset[str] = frozenset(
    {
        "arabic",
        "dutch",
        "english",
        "french",
        "german",
        "hebrew",
        "indonesian",
        "italian",
        "japanese",
        "korean",
        "malay",
        "mandarin chinese",
        "polish",
        "portuguese",
        "spanish",
        "tagalog",
        "thai",
        "turkish",
        "vietnamese",
    }
)

# OpenAI Whisper — broad multilingual fallback, covers everything above.
# Empty set = universal fallback, never blocks routing.
OPENAI_LANGUAGES: frozenset[str] = frozenset()

PROVIDER_LANGUAGES: dict[str, frozenset[str]] = {
    "sarvam": SARVAM_LANGUAGES,
    "meta": META_LANGUAGES,
    "openai": OPENAI_LANGUAGES,
}
