"""
app/providers/factory.py

Provider factory for the multi-provider AI abstraction layer.

Call get_stt_provider() / get_llm_provider() to obtain the active
provider instance selected by settings.STT_PROVIDER / settings.LLM_PROVIDER.

Both functions are intentionally stateless (no singleton caching) so that
the provider selection can be changed between requests in tests without
needing lifespan restarts.  The underlying HTTP clients inside each
provider already handle connection pooling.
"""

from __future__ import annotations

from typing import Optional

from app.core.config import settings
from app.providers.base import BaseLLMProvider, BaseSTTProvider

_KNOWN_STT_PROVIDERS = ("meta", "sarvam", "openai")


def _enabled_stt_providers() -> list[str]:
    """
    Return enabled STT providers from settings.

    STT_PROVIDERS CSV wins when non-empty (e.g. "meta,sarvam").
    Otherwise falls back to single STT_PROVIDER for backward compatibility.
    """
    raw = (getattr(settings, "STT_PROVIDERS", "") or "").strip()
    if raw:
        enabled = [p.lower().strip() for p in raw.split(",") if p.strip()]
        known = [p for p in enabled if p in _KNOWN_STT_PROVIDERS]
        if known:
            return known
    return [(settings.STT_PROVIDER or "meta").lower().strip()]


def route_stt_provider_name(
    languages: Optional[list[str]] = None,
    enabled: Optional[list[str]] = None,
) -> str:
    """
    Pick the STT provider name for a language list.

    - Single enabled provider: returned directly (no list check).
    - Multi: coverage first (most listed languages covered wins),
      rank breaks ties (lowest rank index owned by exactly one provider).
    - No match: first enabled provider.
    """
    from app.providers.stt_languages import PROVIDER_LANGUAGES

    provs = enabled or _enabled_stt_providers()
    if len(provs) == 1:
        return provs[0]

    langs = [(lang or "").strip().lower() for lang in (languages or [])]
    langs = [lang for lang in langs if lang]
    if not langs:
        return provs[0]

    def covers(provider: str, lang: str) -> bool:
        return lang in PROVIDER_LANGUAGES.get(provider, frozenset())

    scores = {
        provider: sum(1 for lang in langs if covers(provider, lang))
        for provider in provs
    }
    top = max(scores.values())
    tied = [provider for provider in provs if scores[provider] == top]
    if len(tied) == 1:
        return tied[0]

    for lang in langs:
        covering = [provider for provider in tied if covers(provider, lang)]
        if len(covering) == 1:
            return covering[0]
    return tied[0]


def _build_stt_provider(provider: str) -> BaseSTTProvider:
    """Instantiate an STT provider by name."""
    if provider == "meta":
        from app.providers.stt.meta import MetaSTTProvider
        return MetaSTTProvider()

    if provider == "sarvam":
        from app.providers.stt.sarvam import SarvamSTTProvider
        return SarvamSTTProvider()

    if provider == "openai":
        from app.providers.stt.openai_whisper import OpenAIWhisperSTTProvider
        return OpenAIWhisperSTTProvider()

    raise ValueError(
        f"Unknown STT provider '{provider}'. "
        "Valid values: meta, sarvam, openai"
    )


def get_stt_provider(
    languages: Optional[list[str]] = None,
) -> BaseSTTProvider:
    """
    Return the active STT provider instance.

    Single-provider mode (STT_PROVIDERS empty): settings.STT_PROVIDER:
        "meta"    → MetaSTTProvider    (default, uses Meta Muse ASR)
        "sarvam"  → SarvamSTTProvider  (Sarvam AI Saaras, great for Indian languages)
        "openai"  → OpenAIWhisperSTTProvider (OpenAI Whisper)

    Multi-provider mode (STT_PROVIDERS="meta,sarvam"): route_stt_provider_name()
    picks by coverage first, language rank breaks ties.

    Raises:
        ValueError: If the routed provider name is not a known value.
    """
    return _build_stt_provider(route_stt_provider_name(languages))


def get_llm_provider() -> BaseLLMProvider:
    """
    Return the active LLM provider instance.

    Provider is selected by settings.LLM_PROVIDER:
        "meta"    → OpenAICompatibleLLMProvider pointed at Meta BASE_URL  (default)
        "openai"  → OpenAICompatibleLLMProvider pointed at OpenAI
        "groq"    → OpenAICompatibleLLMProvider pointed at Groq
        "google"  → GoogleGeminiLLMProvider

    Raises:
        ValueError: If settings.LLM_PROVIDER is not a known value.
    """
    provider = (settings.LLM_PROVIDER or "meta").lower().strip()

    if provider == "meta":
        from app.providers.llm.openai_compatible import OpenAICompatibleLLMProvider
        return OpenAICompatibleLLMProvider(
            api_key=settings.META_API_KEY or "none",
            base_url=settings.META_BASE_URL or "https://api.meta.ai/v1",
            model=settings.DEFAULT_LLM_MODEL or "muse-spark-1.3",
            timeout=20.0,
            max_retries=1,
            use_shared_meta_client=True,
        )

    if provider == "openai":
        from app.providers.llm.openai_compatible import OpenAICompatibleLLMProvider
        return OpenAICompatibleLLMProvider(
            api_key=settings.OPENAI_API_KEY or "none",
            base_url=settings.OPENAI_BASE_URL or None,
            model=settings.OPENAI_LLM_MODEL,
            timeout=20.0,
            max_retries=1,
        )

    if provider == "groq":
        from app.providers.llm.openai_compatible import OpenAICompatibleLLMProvider
        return OpenAICompatibleLLMProvider(
            api_key=settings.GROQ_API_KEY or "none",
            base_url=settings.GROQ_BASE_URL,
            model=settings.GROQ_LLM_MODEL,
            timeout=20.0,
            max_retries=1,
        )

    if provider == "google":
        from app.providers.llm.gemini import GoogleGeminiLLMProvider
        return GoogleGeminiLLMProvider(
            api_key=settings.GEMINI_API_KEY or "",
            model=settings.GEMINI_LLM_MODEL,
            timeout=25.0,
        )

    raise ValueError(
        f"Unknown LLM_PROVIDER '{settings.LLM_PROVIDER}'. "
        "Valid values: meta, openai, groq, google"
    )

