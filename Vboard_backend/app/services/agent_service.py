import asyncio
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

from app.core.exceptions import MetaApiError, RateLimitedError
from app.services import llm_service

_PROMPTS_DIR = Path(__file__).resolve().parent.parent / "prompts"


@dataclass
class AgentResult:
    text: str
    elapsed_ms: float


def _load_prompt(filename: str) -> str:
    """Load prompt content from app/prompts directory."""
    path = _PROMPTS_DIR / filename
    return path.read_text(encoding="utf-8")


_TAG_RE = re.compile(r"(?i)</?(?:text|app|languages)>")


def clean_agent_text(text: str) -> str:
    """Remove literal <text>, <app>, <languages> tags (case-insensitive)."""
    return _TAG_RE.sub("", text)


def build_user_message(
    content: str,
    app: Optional[str] = None,
    languages: Optional[str] = None,
) -> str:
    """Build the exact XML-tagged user prompt for the cleanup LLM call.

    The typed text is the material; app/languages are hints only.
    """
    parts = [f"<text>{clean_agent_text(content)}</text>"]
    if app and app.strip():
        parts.append(f"<app>{clean_agent_text(app).strip()}</app>")
    if languages and languages.strip():
        parts.append(f"<languages>{languages.strip()}</languages>")
    return "\n".join(parts)


async def cleanup_branch(
    content: str,
    languages: Optional[str] = None,
    app: Optional[str] = None,
) -> AgentResult:
    """Execute grammar, punctuation, and translation cleanup using LLM."""
    system_prompt = _load_prompt("text_system.md")
    user_message = build_user_message(content, app=app, languages=languages)

    async def _call_complete() -> llm_service.LLMResult:
        return await llm_service.complete(
            system_prompt, user_message, reasoning_effort="minimal"
        )

    try:
        result = await _call_complete()
    except RateLimitedError:
        raise
    except MetaApiError:
        await asyncio.sleep(1)
        result = await _call_complete()

    if not result.text.strip():
        await asyncio.sleep(1)
        try:
            result = await _call_complete()
        except RateLimitedError:
            raise
        except MetaApiError as exc:
            raise MetaApiError("Empty response from LLM") from exc

        if not result.text.strip():
            raise MetaApiError("Empty response from LLM")

    return AgentResult(
        text=result.text,
        elapsed_ms=result.elapsed_ms,
    )
