"""Test defaults: never inherit the developer's local .env.

The suite verifies default behavior (AUTH_REQUIRED=false, meta providers,
default models). Tests that need something else opt in with monkeypatch.
"""

import pytest

from app.core.config import settings

_PINNED_DEFAULTS = {
    "AUTH_REQUIRED": False,
    "DATABASE_URL": None,
    "STT_PROVIDER": "meta",
    "STT_PROVIDERS": "",
    "LLM_PROVIDER": "meta",
    "DEFAULT_LLM_MODEL": "muse-spark-1.3",
    "DEFAULT_VOICE_MODEL": "muse-voice-transcribe-1.0",
    "META_BASE_URL": "https://api.meta.ai/v1",
    "SPARK_REASONING_EFFORT": "minimal",
    "MAX_AUDIO_DURATION_S": 240.0,
    "MAX_AUDIO_BYTES": 12 * 1024 * 1024,
}


@pytest.fixture(autouse=True)
def _default_config():
    """Force server defaults for the duration of each test."""
    prev = {}
    for key, value in _PINNED_DEFAULTS.items():
        prev[key] = getattr(settings, key, None)
        setattr(settings, key, value)
    try:
        yield
    finally:
        for key, value in prev.items():
            setattr(settings, key, value)
