"""Stateless JWT access-token verification. No DB hit; plan is read from DB later."""

from __future__ import annotations

import jwt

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
