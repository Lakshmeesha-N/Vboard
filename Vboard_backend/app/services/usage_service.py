"""Quota checks + usage writes for voice and cleanup.

Counts only — never transcripts, box text, audio, or tokens.
All DB work uses short-lived sessions; failures in background writes
are logged (numerics only) and never break the client response.
"""

from __future__ import annotations

import time
from dataclasses import dataclass
from datetime import date, datetime, timedelta, timezone
from zoneinfo import ZoneInfo

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.exceptions import AppError, UsageLimitedError
from app.db.models import Device, UsageDaily, User

IST = ZoneInfo("Asia/Kolkata")

# In-memory sliding window for the per-minute cap: key -> request timestamps.
# Single-worker accurate; multi-worker may allow ~N*limit (documented limit).
_hits: dict[str, list[float]] = {}

# Consecutive background usage-write failures (process-local). Reset on
# every successful write; surfaced in the failure log line so a broken
# write path (e.g. DB down) is visible instead of silently free usage.
_consecutive_write_failures: int = 0


def _note_write_failure(op: str, exc: BaseException) -> int:
    """Count a failed usage write and log a clear error line.

    Logs only the exception class name and code location — never counts
   -adjacent values beyond numerics, never text or audio. The response
    still succeeds; callers must not raise. Returns the new count.
    """
    global _consecutive_write_failures
    from loguru import logger

    _consecutive_write_failures += 1
    logger.error(
        "Usage write failed: op={} consecutive_failures={} error={} at {}",
        op,
        _consecutive_write_failures,
        type(exc).__name__,
        _error_location(exc),
    )
    return _consecutive_write_failures


def _note_write_success() -> None:
    """Reset the consecutive-failure count after a successful write."""
    global _consecutive_write_failures
    _consecutive_write_failures = 0


@dataclass
class VoiceCtx:
    user_id: int


def count_words(transcript: str) -> int:
    """Word count from STT text. The text itself is never stored or logged."""
    return len(transcript.split())


def week_monday_ist(now: datetime | None = None) -> date:
    """Monday (Asia/Kolkata) that starts the current quota week."""
    today = (now or datetime.now(timezone.utc)).astimezone(IST).date()
    return date.fromordinal(today.toordinal() - today.weekday())


def _voice_limits(plan: str | None) -> tuple[int, float]:
    if (plan or "free").lower() == "premium":
        return settings.PREMIUM_WEEKLY_WORDS, settings.PREMIUM_WEEKLY_AUDIO_S
    return settings.FREE_WEEKLY_WORDS, settings.FREE_WEEKLY_AUDIO_S


def _cleanup_limits(plan: str | None) -> tuple[int, int]:
    if (plan or "free").lower() == "premium":
        return settings.PREMIUM_WEEKLY_CLEANUPS, settings.PREMIUM_WEEKLY_CLEANUP_CHARS
    return settings.FREE_WEEKLY_CLEANUPS, settings.FREE_WEEKLY_CLEANUP_CHARS


def resolve_user(session: Session, public_id: str) -> User:
    """Map JWT sub -> internal user. Plan always comes from this row."""
    user = session.execute(
        select(User).where(User.public_id == public_id)
    ).scalar_one_or_none()
    if user is None or user.deleted_at is not None:
        raise AppError("Account not found", status_code=401)
    return user


def check_rate_min(key: str) -> None:
    """Sliding 60s window: settings.REQ_PER_MIN requests max per key."""
    now = time.monotonic()
    window = [t for t in _hits.get(key, []) if now - t < 60.0]
    if len(window) >= settings.REQ_PER_MIN:
        _hits[key] = window
        raise UsageLimitedError("Too many requests, slow down")
    window.append(now)
    _hits[key] = window


def _week_sums(
    session: Session, user_id: int, monday: date
) -> tuple[int, float, int, int]:
    row = session.execute(
        select(
            func.coalesce(func.sum(UsageDaily.words), 0),
            func.coalesce(func.sum(UsageDaily.audio_seconds), 0.0),
            func.coalesce(func.sum(UsageDaily.cleanups), 0),
            func.coalesce(func.sum(UsageDaily.cleanup_chars), 0),
        ).where(UsageDaily.user_id == user_id, UsageDaily.day >= monday)
    ).one()
    return int(row[0]), float(row[1]), int(row[2]), int(row[3])


def precheck_voice(public_id: str) -> VoiceCtx:
    """Auth-on gate for /v1/process + /v1/stream hello. Raises 401/429."""
    from app.db.session import session_scope

    with session_scope() as session:
        user = resolve_user(session, public_id)
        check_rate_min(f"voice:{user.id}")
        max_words, max_audio_s = _voice_limits(user.plan)
        monday = week_monday_ist()
        used_words, used_audio_s, _, _ = _week_sums(session, user.id, monday)
        if used_words >= max_words or used_audio_s >= max_audio_s:
            raise UsageLimitedError()
        return VoiceCtx(user_id=user.id)


def precheck_cleanup(public_id: str, content_chars: int) -> VoiceCtx:
    """Auth-on gate for /v1/agent. Raises 401/429."""
    from app.db.session import session_scope

    with session_scope() as session:
        user = resolve_user(session, public_id)
        check_rate_min(f"cleanup:{user.id}")
        max_count, max_chars = _cleanup_limits(user.plan)
        monday = week_monday_ist()
        _, _, used_count, used_chars = _week_sums(session, user.id, monday)
        if used_count >= max_count or used_chars + content_chars > max_chars:
            raise UsageLimitedError()
        return VoiceCtx(user_id=user.id)


def _today_row(session: Session, user_id: int) -> UsageDaily:
    today = datetime.now(timezone.utc).astimezone(IST).date()
    row = session.execute(
        select(UsageDaily).where(UsageDaily.user_id == user_id, UsageDaily.day == today)
    ).scalar_one_or_none()
    if row is None:
        # Explicit zeros: SQLAlchemy column defaults materialize only at
        # flush, so attribute reads before that return None (-> TypeError).
        row = UsageDaily(
            user_id=user_id, day=today, words=0, audio_seconds=0.0,
            cleanups=0, cleanup_chars=0,
        )
        session.add(row)
    return row


def _error_location(exc: BaseException) -> str:
    """Code location of the failure as file:line in func — no values, ever."""
    import traceback

    frames = traceback.extract_tb(exc.__traceback__)
    # Innermost app frame; stdlib/site-packages frames carry no signal.
    for frame in reversed(frames):
        filename = frame.filename.replace("\\", "/")
        if "/app/" in filename or filename.startswith("app/"):
            tail = filename.rsplit("/app/", 1)[-1]
            return f"app/{tail}:{frame.lineno} in {frame.name}"
    if frames:
        last = frames[-1]
        return f"{last.filename}:{last.lineno} in {last.name}"
    return "unknown location"


def upsert_device(
    session: Session,
    user_id: int,
    device_id: str | None,
    app_version: str | None = None,
) -> None:
    """Create or refresh a device row: bind to user, bump last_seen."""
    if not device_id:
        return
    dev = session.execute(
        select(Device).where(Device.device_id == device_id)
    ).scalar_one_or_none()
    now = datetime.now(timezone.utc)
    if dev is None:
        session.add(
            Device(
                user_id=user_id,
                device_id=device_id,
                app_version=app_version,
                last_seen=now,
            )
        )
    else:
        dev.user_id = user_id
        dev.last_seen = now
        if app_version:
            dev.app_version = app_version


def _touch_device(
    session: Session,
    user_id: int,
    device_id: str | None,
    app_version: str | None = None,
) -> None:
    """Legacy alias for upsert_device (voice path keeps calling this name)."""
    upsert_device(session, user_id, device_id, app_version)


def record_voice(
    user_id: int,
    words: int,
    audio_seconds: float,
    device_id: str | None = None,
) -> None:
    """Background write after the response. Never raises to the client."""
    from loguru import logger

    from app.db.session import session_scope

    try:
        with session_scope() as session:
            row = _today_row(session, user_id)
            row.words += max(words, 0)
            row.audio_seconds += max(audio_seconds, 0.0)
            _touch_device(session, user_id, device_id)
    except Exception as exc:
        _note_write_failure("voice", exc)
    else:
        _note_write_success()
        logger.info("Usage saved: words={}", words)


def record_cleanup(user_id: int, content_chars: int) -> None:
    """Background write for /v1/agent. Never raises to the client."""
    from loguru import logger

    from app.db.session import session_scope

    try:
        with session_scope() as session:
            row = _today_row(session, user_id)
            row.cleanups += 1
            row.cleanup_chars += max(content_chars, 0)
    except Exception as exc:
        _note_write_failure("cleanup", exc)
    else:
        _note_write_success()
        logger.info("Usage saved: cleanups=1")


def resets_at_ist(now: datetime | None = None) -> str:
    """Next Monday 00:00 Asia/Kolkata as ISO string with +05:30 offset."""
    from datetime import time as _time

    monday = week_monday_ist(now)
    reset = datetime.combine(monday + timedelta(days=7), _time.min, tzinfo=IST)
    return reset.isoformat()


def streak_days(session: Session, user_id: int, today: date | None = None) -> int:
    """Consecutive India-time days with words>0 or cleanups>0.

    Counts back from today, or from yesterday when today has no usage yet.
    """
    if today is None:
        today = datetime.now(timezone.utc).astimezone(IST).date()
    rows = session.execute(
        select(UsageDaily.day).where(
            UsageDaily.user_id == user_id,
            UsageDaily.day <= today,
            ((UsageDaily.words > 0) | (UsageDaily.cleanups > 0)),
        )
    ).all()
    active = {r[0] for r in rows}
    day = today if today in active else today - timedelta(days=1)
    if day not in active:
        return 0
    count = 0
    while day in active:
        count += 1
        day -= timedelta(days=1)
    return count


def me_summary(session: Session, user: User) -> dict:
    """Read-only account snapshot for GET /v1/me. Never exposes audio caps."""
    max_words, _ = _voice_limits(user.plan)
    max_cleanups, _ = _cleanup_limits(user.plan)
    monday = week_monday_ist()
    used_words, _, used_cleanups, _ = _week_sums(session, user.id, monday)
    today = datetime.now(timezone.utc).astimezone(IST).date()
    consent_ts = user.consent_updated_at
    if consent_ts is not None and consent_ts.tzinfo is None:
        consent_ts = consent_ts.replace(tzinfo=timezone.utc)
    delete_ts = user.data_delete_requested_at
    if delete_ts is not None and delete_ts.tzinfo is None:
        delete_ts = delete_ts.replace(tzinfo=timezone.utc)
    return {
        "user": {
            "id": user.public_id,
            "email": user.email,
            "name": user.name,
            "training_consent": bool(user.training_consent),
            "consent_updated_at": consent_ts.isoformat() if consent_ts else None,
            "data_delete_requested_at": (
                delete_ts.isoformat() if delete_ts else None
            ),
        },
        "plan": user.plan,
        "voice": {
            "words_used": used_words,
            "words_limit": max_words,
            "resets_at": resets_at_ist(),
        },
        "cleanup": {"used": used_cleanups, "limit": max_cleanups},
        "streak_days": streak_days(session, user.id, today),
    }
