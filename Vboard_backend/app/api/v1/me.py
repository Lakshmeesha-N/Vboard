"""GET/PATCH/DELETE /v1/me — account self-service. Always requires the access JWT."""

from datetime import datetime, timezone

from fastapi import APIRouter, Request

from app.core.config import settings
from app.schemas.me import (
    MeConsentResponse,
    MeConsentUpdate,
    MeDataDeleteResponse,
    MeNameUpdate,
    MeResponse,
)

router = APIRouter()


@router.get("/me", response_model=MeResponse)
async def get_me(request: Request) -> MeResponse:
    """Return plan, weekly usage, reset time and streak for the token owner."""
    # Lazy imports keep the app bootable without jwt/sqlalchemy installed.
    from app.core.exceptions import AppError
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)
    public_id = auth_service.verify_access_token(token)

    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(session, public_id)
        return MeResponse(**usage_service.me_summary(session, user))


@router.patch("/me", response_model=MeResponse)
async def update_me_name(payload: MeNameUpdate, request: Request) -> MeResponse:
    """Change only the display name. Blank or over-long names are rejected."""
    # Lazy imports keep the app bootable without jwt/sqlalchemy installed.
    from app.core.exceptions import AppError
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)
    name = (payload.name or "").strip()
    if not name or len(name) > 255:
        raise AppError("Invalid name", status_code=400)

    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(
            session, auth_service.verify_access_token(token)
        )
        user.name = name
        return MeResponse(**usage_service.me_summary(session, user))


@router.patch("/me/consent", response_model=MeConsentResponse)
async def update_me_consent(
    payload: MeConsentUpdate, request: Request
) -> MeConsentResponse:
    """Set opt-in voice-sample consent for the token owner.

    Takes effect immediately: sample saves re-read training_consent from
    the DB at save time. Non-bool payloads are rejected with 422 by the
    strict schema before this handler runs.
    """
    # Lazy imports keep the app bootable without jwt/sqlalchemy installed.
    from app.core.exceptions import AppError
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)

    from app.db.models import CONSENT_POLICY_VERSION
    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(
            session, auth_service.verify_access_token(token)
        )
        user.training_consent = payload.training_consent
        user.consent_updated_at = datetime.now(timezone.utc)
        user.consent_policy_version = CONSENT_POLICY_VERSION
        return MeConsentResponse(training_consent=user.training_consent)


@router.delete("/me/data", response_model=MeDataDeleteResponse)
async def delete_me_data(request: Request) -> MeDataDeleteResponse:
    """Record the caller's voice-data deletion request (mark only).

    Sets consent off (so nothing new is saved) and stamps
    data_delete_requested_at; files/rows are NOT deleted here — the team
    handles actual deletion later from that timestamp. Idempotent:
    repeat calls keep the original requested_at. Counts are always 0.
    """
    # Lazy imports keep the app bootable without jwt/sqlalchemy installed.
    from app.core.exceptions import AppError
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)

    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(
            session, auth_service.verify_access_token(token)
        )
        user.training_consent = False
        user.consent_updated_at = datetime.now(timezone.utc)
        if user.data_delete_requested_at is None:
            user.data_delete_requested_at = user.consent_updated_at
        requested_at = user.data_delete_requested_at
        if requested_at is not None and requested_at.tzinfo is None:
            requested_at = requested_at.replace(tzinfo=timezone.utc)

    return MeDataDeleteResponse(
        deleted_files=0,
        deleted_rows=0,
        failed=0,
        deletion_requested=True,
        requested_at=requested_at.isoformat() if requested_at else None,
    )


@router.delete("/me", status_code=204)
async def delete_me(request: Request):
    """Soft-delete the account: revoke all tokens, wipe devices, keep usage counts."""
    # Lazy imports keep the app bootable without jwt/sqlalchemy installed.
    from app.core.exceptions import AppError
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)

    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(
            session, auth_service.verify_access_token(token)
        )
        auth_service.delete_account(session, user)
    return None
