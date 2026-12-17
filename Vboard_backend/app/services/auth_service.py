"""Stateless JWT access-token verification. No DB hit; plan is read from DB later."""

from __future__ import annotations

import hashlib
import secrets
from datetime import datetime, timedelta, timezone

import jwt
from loguru import logger
from sqlalchemy import select

from app.core.config import settings
from app.core.exceptions import AppError


def extract_bearer(auth_header: str | None) -> str | None:
    """Return the token from 'Bearer <token>', or None when absent/malformed."""
    if not auth_header:
        return None
    scheme, _, token = auth_header.partition(" ")
    if scheme.lower() != "bearer" or not token.strip():
        return None
    return token.strip()


def verify_access_token(token: str) -> str:
    """Verify a short-lived access JWT and return its `sub` (users.public_id).

    Raises:
        AppError(401): missing secret, expired/invalid token, or missing sub.
    Never logs the token.
    """
    if not settings.JWT_SECRET:
        raise AppError("Authentication is not configured", status_code=501)
    try:
        payload = jwt.decode(
            token,
            settings.JWT_SECRET,
            algorithms=[settings.JWT_ALGORITHM],
            options={"require": ["exp", "sub"]},
        )
    except jwt.ExpiredSignatureError:
        raise AppError("Token has expired", status_code=401)
    except jwt.InvalidTokenError:
        raise AppError("Invalid token", status_code=401)
    sub = payload.get("sub")
    if not sub or not isinstance(sub, str):
        raise AppError("Invalid token", status_code=401)
    return sub


def mint_access_token(public_id: str) -> tuple[str, int]:
    """Sign a short-lived access JWT for `sub`=public_id. Returns (token, expires_in_s)."""
    if not settings.JWT_SECRET:
        raise AppError("Authentication is not configured", status_code=501)
    expires_in = settings.JWT_ACCESS_MINUTES * 60
    now = datetime.now(timezone.utc)
    token = jwt.encode(
        {
            "sub": public_id,
            "iat": now,
            "exp": now + timedelta(seconds=expires_in),
        },
        settings.JWT_SECRET,
        algorithm=settings.JWT_ALGORITHM,
    )
    return token, expires_in


def _as_aware(dt: datetime) -> datetime:
    """SQLite returns naive datetimes; Postgres returns aware. Normalize."""
    return dt if dt.tzinfo is not None else dt.replace(tzinfo=timezone.utc)


def hash_refresh_token(raw: str) -> str:
    """SHA-256 hex of a refresh token. Only the hash is ever persisted."""
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def new_refresh_token() -> tuple[str, str]:
    """Return (raw_token, token_hash). The raw value leaves the server once."""
    raw = secrets.token_urlsafe(48)
    return raw, hash_refresh_token(raw)


def _google_audiences() -> list[str]:
    """Allowed Google audiences: GOOGLE_CLIENT_ID + GOOGLE_CLIENT_IDS combined.

    Deduped, blanks dropped, single-ID setups behave exactly as before.
    """
    seen: list[str] = []
    raw = [settings.GOOGLE_CLIENT_ID or ""]
    raw.extend((settings.GOOGLE_CLIENT_IDS or "").split(","))
    for entry in raw:
        entry = entry.strip()
        if entry and entry not in seen:
            seen.append(entry)
    return seen


def verify_google_id_token(id_token_str: str) -> dict:
    """Verify a Google ID token: signature, expiry, audience, verified email.

    Returns the token payload (sub, email, name). Raises AppError 401.
    Never logs the token.
    """
    from google.auth.transport import requests as google_requests
    from google.oauth2 import id_token as google_id_token

    audience = _google_audiences()
    if not audience:
        raise AppError("Google login is not configured", status_code=501)
    try:
        payload = google_id_token.verify_oauth2_token(
            id_token_str, google_requests.Request(), audience
        )
    except ValueError:
        raise AppError("Invalid Google token", status_code=401)
    if not payload.get("email_verified"):
        raise AppError("Google email is not verified", status_code=401)
    if not payload.get("sub") or not payload.get("email"):
        raise AppError("Invalid Google token", status_code=401)
    return payload


def google_login(session, id_token_str: str, device_id=None, app_version=None) -> dict:
    """Find-or-create user by google_sub, upsert device, issue token pair.

    A soft-deleted account signing in again is reactivated on its SAME row,
    so weekly usage counts carry over instead of resetting. Stores only the
    refresh-token hash. Returns the response payload dict.
    """
    from app.db.models import RefreshToken, User
    from app.services import usage_service

    payload = verify_google_id_token(id_token_str)
    user = session.execute(
        select(User).where(User.google_sub == payload["sub"])
    ).scalar_one_or_none()
    if user is None:
        user = session.execute(
            select(User).where(User.email == payload["email"])
        ).scalar_one_or_none()
        if user is None:
            user = User(plan="free")
            session.add(user)
            session.flush()
        user.google_sub = payload["sub"]
    if user.deleted_at is not None:
        user.deleted_at = None  # reactivated: usage rows were kept, counts carry over
    user.email = payload["email"]
    if payload.get("name"):
        user.name = payload["name"]
    session.flush()

    usage_service.upsert_device(session, user.id, device_id, app_version)

    raw_refresh, refresh_hash = new_refresh_token()
    session.add(
        RefreshToken(
            user_id=user.id,
            device_id=device_id,
            token_hash=refresh_hash,
            expires_at=datetime.now(timezone.utc)
            + timedelta(days=settings.REFRESH_TOKEN_DAYS),
        )
    )
    session.flush()

    access_token, expires_in = mint_access_token(user.public_id)
    return {
        "access_token": access_token,
        "refresh_token": raw_refresh,
        "expires_in": expires_in,
        "user": {"id": user.public_id, "email": user.email, "name": user.name},
    }


def logout_device(session, user_id: int, device_id=None) -> int:
    """Revoke this device's live refresh tokens. Idempotent: unknown → 0."""
    from app.db.models import RefreshToken

    if not device_id:
        return 0
    result = session.execute(
        RefreshToken.__table__.update()
        .where(
            RefreshToken.user_id == user_id,
            RefreshToken.device_id == device_id,
            RefreshToken.revoked_at.is_(None),
        )
        .values(revoked_at=datetime.now(timezone.utc))
    )
    return result.rowcount or 0


def delete_account(session, user) -> None:
    """Soft-delete the user, revoke all tokens, wipe devices.

    Usage rows are KEPT (counts only, no PII) so a re-login on the same
    account reactivates with weekly counts carried over, not reset.
    Opt-in voice samples are purged best-effort (never blocks deletion).
    """
    from sqlalchemy import delete as sa_delete

    from app.db.models import Device, RefreshToken

    now = datetime.now(timezone.utc)
    user.deleted_at = now
    session.execute(
        RefreshToken.__table__.update()
        .where(
            RefreshToken.user_id == user.id,
            RefreshToken.revoked_at.is_(None),
        )
        .values(revoked_at=now)
    )
    session.execute(sa_delete(Device).where(Device.user_id == user.id))
    # Best-effort: purge opt-in voice samples (objects + rows). This must
    # never block or fail the account deletion, so failures are swallowed
    # here (only the exception class name is logged — never any values).
    try:
        from app.services import storage_service

        storage_service.delete_user_samples(user.id)
    except Exception as exc:  # noqa: BLE001 — account deletion must succeed
        logger.error(
            "Voice sample purge on account delete failed: error={}",
            type(exc).__name__,
        )


def logout_all(session, user_id: int) -> int:
    """Revoke every live refresh token of the user (all devices)."""
    from app.db.models import RefreshToken

    result = session.execute(
        RefreshToken.__table__.update()
        .where(
            RefreshToken.user_id == user_id,
            RefreshToken.revoked_at.is_(None),
        )
        .values(revoked_at=datetime.now(timezone.utc))
    )
    return result.rowcount or 0


def refresh_session(session, raw_token: str, device_id=None) -> dict:
    """Rotate a refresh token: revoke the old row, issue a new pair.

    Reuse of a revoked token revokes that device's whole session.
    Raises AppError 401 on invalid/expired/revoked tokens. Never logs tokens.
    """
    from app.db.models import RefreshToken, User

    row = session.execute(
        select(RefreshToken).where(
            RefreshToken.token_hash == hash_refresh_token(raw_token)
        )
    ).scalar_one_or_none()
    if row is None:
        raise AppError("Invalid refresh token", status_code=401)
    if row.revoked_at is not None:
        # Reuse detected: burn the whole device session, force re-login.
        # Commit BEFORE raising: the caller's session_scope() rolls back
        # on exception, which would otherwise undo this revocation.
        session.execute(
            RefreshToken.__table__.update()
            .where(
                RefreshToken.user_id == row.user_id,
                RefreshToken.device_id == row.device_id,
                RefreshToken.revoked_at.is_(None),
            )
            .values(revoked_at=datetime.now(timezone.utc))
        )
        session.commit()
        raise AppError("Session revoked, please log in again", status_code=401)
    if _as_aware(row.expires_at) <= datetime.now(timezone.utc):
        raise AppError("Refresh token has expired", status_code=401)
    if (
        device_id
        and row.device_id
        and device_id != row.device_id
    ):
        raise AppError("Invalid refresh token", status_code=401)

    user = session.get(User, row.user_id)
    if user is None or user.deleted_at is not None:
        raise AppError("Account not found", status_code=401)

    row.revoked_at = datetime.now(timezone.utc)
    raw_refresh, refresh_hash = new_refresh_token()
    session.add(
        RefreshToken(
            user_id=user.id,
            device_id=row.device_id,
            token_hash=refresh_hash,
            expires_at=datetime.now(timezone.utc)
            + timedelta(days=settings.REFRESH_TOKEN_DAYS),
        )
    )
    session.flush()

    access_token, expires_in = mint_access_token(user.public_id)
    return {
        "access_token": access_token,
        "refresh_token": raw_refresh,
        "expires_in": expires_in,
        "user": {"id": user.public_id, "email": user.email, "name": user.name},
    }
