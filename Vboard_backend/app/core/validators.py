import re
from typing import Optional

from loguru import logger

from app.core.audio import META_SUPPORTED_LANGUAGES
from app.core.config import settings
from app.core.exceptions import InvalidRequestError

DEVICE_ID_PATTERN = re.compile(r"^[a-zA-Z0-9_-]{1,64}$")

# Source-app labels are free-form client hints (e.g. "Gmail"). Only these
# characters survive sanitizing; the result is capped in length below.
MAX_APP_LABEL_LENGTH: int = 64
_APP_SAFE_CHARS_RE = re.compile(r"[^A-Za-z0-9 ._-]")
_CANONICAL_LANGUAGE_MAP: dict[str, str] = {
    lang.lower(): lang for lang in META_SUPPORTED_LANGUAGES
}


def validate_device_id(device_id: Optional[str]) -> Optional[str]:
    """
    Validate device identifier format and log validated ID.

    Raises:
        InvalidRequestError: If device_id does not match [a-zA-Z0-9_-]{1,64}.
    """
    if device_id is None:
        return None

    if not isinstance(device_id, str) or not DEVICE_ID_PATTERN.match(device_id):
        raise InvalidRequestError(
            "Invalid device_id: must be 1-64 alphanumeric "
            "characters, underscores, or hyphens"
        )

    # Log ONLY the validated device identifier
    logger.info("Processing audio request for device: {}", device_id)
    return device_id


def safe_device_label(device_id: object) -> str:
    """Log-safe device label: the id when valid, else a fixed placeholder.

    Use this for any logging that happens before validate_device_id runs,
    so raw attacker-controlled input never reaches the log stream.
    None maps to "none" (legacy), anything invalid maps to "invalid".
    """
    if device_id is None:
        return "none"
    if isinstance(device_id, str) and DEVICE_ID_PATTERN.match(device_id):
        return device_id
    return "invalid"


def sanitize_app(app: object) -> Optional[str]:
    """Sanitize a source-app label, or return None when it must be ignored.

    Keeps only letters, numbers, space, dot, dash, and underscore; trims
    surrounding spaces and caps the length at MAX_APP_LABEL_LENGTH. When
    nothing is left (non-string, empty after cleaning) the result is None,
    which downstream code treats as empty — never an error, so old
    clients keep working.
    """
    if not isinstance(app, str):
        return None
    cleaned = _APP_SAFE_CHARS_RE.sub("", app).strip()
    if not cleaned:
        return None
    return cleaned[:MAX_APP_LABEL_LENGTH]


def validate_context_text(context_text: Optional[str]) -> Optional[str]:
    """
    Validate context_text length without logging its content.

    Raises:
        InvalidRequestError: If context_text exceeds maximum character limit.
    """
    if context_text is None:
        return None

    if len(context_text) > settings.MAX_CONTEXT_TEXT_LENGTH:
        raise InvalidRequestError(
            f"context_text exceeds maximum limit of "
            f"{settings.MAX_CONTEXT_TEXT_LENGTH} characters"
        )

    # Strictly never logged for user privacy
    return context_text


def parse_languages(languages: Optional[str]) -> Optional[list[str]]:
    """
    Parse, canonicalize, and validate language hints.

    - Matches case-insensitively against Meta's 25 supported languages.
    - Drops unknown language names silently.
    - Order-free: returns canonical names sorted (frontend order is ignored,
      the hint list is an unordered set, never a ranking).
    - Trims to first 5 valid languages if more than 5 are provided.
    - Returns None if no valid languages remain.
    """
    if not languages:
        return None

    valid_langs: list[str] = []
    seen: set[str] = set()

    for item in languages.split(","):
        cleaned = item.strip().lower()
        if not cleaned:
            continue
        canonical = _CANONICAL_LANGUAGE_MAP.get(cleaned)
        if canonical and canonical not in seen:
            seen.add(canonical)
            valid_langs.append(canonical)

    if not valid_langs:
        return None

    # Sorted: the hint list is an unordered set, never a ranking.
    # Trim to maximum allowed languages count (5).
    return sorted(valid_langs)[: settings.MAX_LANGUAGES_COUNT]


def parse_is_password_field(value: object) -> bool:
    """Fail-safe password-field flag for the save decision only.

    Returns False ONLY for an explicit false ("false"/"0"/False).
    Anything else — garbage, empty, or a present-but-meaningless value —
    returns True (don't save). This never blocks voice processing; it
    only gates whether a voice sample may be stored. Callers that must
    treat an absent field as False (old clients) check for absent
    before calling this.
    """
    if value is False:
        return False
    if isinstance(value, str) and value.strip().lower() in ("false", "0"):
        return False
    return True
