"""Opt-in voice-sample storage: S3-compatible objects + Postgres metadata rows.

The rest of the backend only calls this module's small interface:
`save_voice_sample`, `delete_user_samples`, `purge_expired_samples`.
Audio bytes live in object storage; Postgres holds the storage path plus
the transcript/cleaned-text pair (see app.db.models.VoiceSample).

Rules enforced here, at save time:
- password fields are never saved;
- only users whose `training_consent` is currently true are saved
  (re-read from the DB on every save; missing/deleted users are skipped);
- empty transcripts are never saved;
- unconfigured storage (any STORAGE_* value missing) skips quietly.

`save_voice_sample` NEVER raises: voice must never break because saving
failed. Logs carry outcome codes, byte counts, exception class names and
code locations only — never audio, text, keys, endpoints, or exception
messages.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
from uuid import uuid4

from loguru import logger
from sqlalchemy import delete, select

from app.core.config import settings
from app.db.models import User, VoiceSample

RETENTION_DAYS = 90
_DELETE_BATCH = 500

# Lazy boto3 client singleton (created on first use, when configured).
# Tests may substitute a fake by setting this module attribute.
_client = None


def _error_location(exc: BaseException) -> str:
    """Code location of the failure as file:line in func — no values, ever."""
    import traceback

    frames = traceback.extract_tb(exc.__traceback__)
    for frame in reversed(frames):
        filename = frame.filename.replace("\\", "/")
        if "/app/" in filename or filename.startswith("app/"):
            tail = filename.rsplit("/app/", 1)[-1]
            return f"app/{tail}:{frame.lineno} in {frame.name}"
    if frames:
        last = frames[-1]
        return f"{last.filename}:{last.lineno} in {last.name}"
    return "unknown location"


def _log_failure(outcome: str, exc: BaseException) -> None:
    logger.error(
        "Voice sample {} failed: error={} at {}",
        outcome,
        type(exc).__name__,
        _error_location(exc),
    )


def _get_client():
    """Return the S3 client, creating it on first use. None when unconfigured."""
    global _client
    if _client is not None:
        return _client
    if not (
        settings.STORAGE_ENDPOINT
        and settings.STORAGE_BUCKET
        and settings.STORAGE_KEY
        and settings.STORAGE_SECRET
    ):
        return None
    import boto3
    from botocore.config import Config

    # Neon Object Storage requires path-style addressing + SigV4; both are
    # also accepted by Cloudflare R2 and AWS S3, so one client shape works
    # across providers switched purely by env vars.
    _client = boto3.client(
        "s3",
        endpoint_url=settings.STORAGE_ENDPOINT,
        aws_access_key_id=settings.STORAGE_KEY,
        aws_secret_access_key=settings.STORAGE_SECRET,
        region_name=settings.STORAGE_REGION or "auto",
        config=Config(
            signature_version="s3v4",
            s3={"addressing_style": "path"},
        ),
    )
    return _client


def _language_value(languages: list[str] | str | None) -> str | None:
    """Join language hints into the nullable String(64) column value."""
    if not languages:
        return None
    if isinstance(languages, str):
        value = languages.strip()
    else:
        value = ",".join(p.strip() for p in languages if p and p.strip())
    return value[:64] or None


def _delete_objects(client, paths: list[str]) -> tuple[list[str], list[str]]:
    """Best-effort bulk delete. Returns (deleted_keys, failed_keys)."""
    deleted: list[str] = []
    failed: list[str] = []
    for start in range(0, len(paths), _DELETE_BATCH):
        batch = paths[start : start + _DELETE_BATCH]
        try:
            resp = client.delete_objects(
                Bucket=settings.STORAGE_BUCKET,
                Delete={
                    "Objects": [{"Key": p} for p in batch],
                    "Quiet": True,
                },
            )
        except Exception as exc:  # noqa: BLE001 — fall back to per-key deletes
            _log_failure("object_delete_bulk", exc)
            # Provider may not support bulk delete: delete one by one,
            # keeping the same deleted/failed counts behavior.
            for key in batch:
                try:
                    client.delete_object(
                        Bucket=settings.STORAGE_BUCKET, Key=key
                    )
                    deleted.append(key)
                except Exception as key_exc:  # noqa: BLE001 — counted, not raised
                    _log_failure("object_delete", key_exc)
                    failed.append(key)
            continue
        error_keys = {e.get("Key") for e in (resp or {}).get("Errors", [])}
        deleted.extend(p for p in batch if p not in error_keys)
        failed.extend(p for p in batch if p in error_keys)
    return deleted, failed


def _delete_rows(ids: list[int]) -> int:
    """Delete VoiceSample rows by id in batches. Returns rows deleted."""
    if not ids:
        return 0
    from app.db.session import session_scope

    deleted = 0
    with session_scope() as session:
        for start in range(0, len(ids), _DELETE_BATCH):
            chunk = ids[start : start + _DELETE_BATCH]
            result = session.execute(
                delete(VoiceSample).where(VoiceSample.id.in_(chunk))
            )
            deleted += result.rowcount or 0
    return deleted


def save_voice_sample(
    user_id: int,
    audio_bytes: bytes,
    transcript: str,
    cleaned_text: str | None,
    languages: list[str] | str | None,
    app: str | None,
    is_password_field: bool,
) -> None:
    """Save one opt-in voice sample. NEVER raises.

    Uploads the audio to object storage first, then inserts the metadata
    row; if the insert fails, the uploaded object is deleted best-effort.
    """
    try:
        if is_password_field:
            logger.info("Voice sample skipped: outcome=password_field")
            return
        if not transcript or not transcript.strip():
            logger.info("Voice sample skipped: outcome=empty_transcript")
            return
        client = _get_client()
        if client is None:
            logger.info("Voice sample skipped: outcome=storage_disabled")
            return

        from app.db.session import session_scope

        # Consent is re-read here, at save time — not captured at request time.
        with session_scope() as session:
            user = session.get(User, user_id)
            if user is None or user.deleted_at is not None:
                logger.info("Voice sample skipped: outcome=user_missing")
                return
            if not user.training_consent:
                logger.info("Voice sample skipped: outcome=no_consent")
                return
            public_id = user.public_id

        storage_path = f"users/{public_id}/{uuid4()}.wav"
        client.put_object(
            Bucket=settings.STORAGE_BUCKET,
            Key=storage_path,
            Body=audio_bytes,
            ContentType="audio/wav",
        )

        try:
            with session_scope() as session:
                session.add(
                    VoiceSample(
                        user_id=user_id,
                        storage_path=storage_path,
                        transcript=transcript,
                        cleaned_text=cleaned_text,
                        language=_language_value(languages),
                        app=app[:64] if app else None,
                    )
                )
        except Exception as exc:  # noqa: BLE001 — compensate, never raise
            try:
                client.delete_object(
                    Bucket=settings.STORAGE_BUCKET, Key=storage_path
                )
            except Exception:  # noqa: BLE001, S110 — best-effort cleanup
                pass
            _log_failure("insert", exc)
            return

        logger.info("Voice sample saved: bytes={}", len(audio_bytes))
    except Exception as exc:  # noqa: BLE001 — saving must never break voice
        _log_failure("save", exc)


def delete_user_samples(user_id: int) -> dict[str, int]:
    """Delete one user's sample objects + rows. Returns counts.

    Rows whose objects could not be deleted are kept (so the delete can be
    retried); counts report `deleted_files`, `deleted_rows`, `failed`.
    Storage errors are counted, not raised; DB errors propagate.
    """
    counts = {"deleted_files": 0, "deleted_rows": 0, "failed": 0}
    from app.db.session import session_scope

    with session_scope() as session:
        rows = session.execute(
            select(VoiceSample.id, VoiceSample.storage_path).where(
                VoiceSample.user_id == user_id
            )
        ).all()
    if not rows:
        return counts

    client = _get_client()
    if client is None:
        counts["failed"] = len(rows)
        logger.info(
            "Voice sample delete skipped: outcome=storage_disabled failed={}",
            len(rows),
        )
        return counts

    deleted_keys, failed_keys = _delete_objects(
        client, [path for _, path in rows]
    )
    deleted_ids = [
        row_id for row_id, path in rows if path in set(deleted_keys)
    ]
    counts["deleted_files"] = len(deleted_keys)
    counts["failed"] = len(failed_keys)
    counts["deleted_rows"] = _delete_rows(deleted_ids)
    logger.info(
        "Voice samples deleted for user: files={} rows={} failed={}",
        counts["deleted_files"],
        counts["deleted_rows"],
        counts["failed"],
    )
    return counts


def purge_expired_samples(now: datetime) -> dict[str, int]:
    """Delete samples older than the retention window (90 days).

    Batches of 500 by age; stops when a batch makes no progress so a
    permanently failing object cannot loop forever. Storage errors are
    counted, not raised; DB errors propagate. Returns the same counts
    shape as `delete_user_samples`.
    """
    counts = {"deleted_files": 0, "deleted_rows": 0, "failed": 0}
    if now.tzinfo is None:
        now = now.replace(tzinfo=timezone.utc)
    cutoff = now - timedelta(days=RETENTION_DAYS)

    from app.db.session import session_scope

    while True:
        with session_scope() as session:
            rows = session.execute(
                select(VoiceSample.id, VoiceSample.storage_path)
                .where(VoiceSample.created_at < cutoff)
                .order_by(VoiceSample.created_at)
                .limit(_DELETE_BATCH)
            ).all()
        if not rows:
            break

        client = _get_client()
        if client is None:
            counts["failed"] += len(rows)
            logger.info(
                "Voice sample purge skipped: outcome=storage_disabled failed={}",
                len(rows),
            )
            break

        deleted_keys, failed_keys = _delete_objects(
            client, [path for _, path in rows]
        )
        deleted_id_set = {
            row_id for row_id, path in rows if path in set(deleted_keys)
        }
        counts["deleted_files"] += len(deleted_keys)
        counts["failed"] += len(failed_keys)
        counts["deleted_rows"] += _delete_rows(sorted(deleted_id_set))
        if not deleted_keys:
            break

    logger.info(
        "Voice sample purge done: files={} rows={} failed={}",
        counts["deleted_files"],
        counts["deleted_rows"],
        counts["failed"],
    )
    return counts
