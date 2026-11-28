"""POST /v1/auth/* — login, refresh. Always rate-limited."""

from fastapi import APIRouter, Request

from app.core.config import settings
from app.schemas.auth import (
    AuthTokensResponse,
    GoogleLoginRequest,
    LogoutRequest,
    RefreshRequest,
)

router = APIRouter()
auth_router = router


@router.post("/auth/google", response_model=AuthTokensResponse)
async def login_with_google(payload: GoogleLoginRequest, request: Request):
    """Verify the Google ID token, find-or-create the user, issue a pair."""
    # Lazy imports keep the app bootable without optional deps installed.
    from app.core.exceptions import AppError
    from app.core.validators import validate_device_id
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    validate_device_id(payload.device_id)

    client_ip = request.client.host if request.client else "unknown"
    usage_service.check_rate_min(f"auth:{payload.device_id or client_ip}")

    from app.db.session import session_scope

    with session_scope() as session:
        return AuthTokensResponse(
            **auth_service.google_login(
                session,
                payload.id_token,
                payload.device_id,
                payload.app_version,
            )
        )


@router.post("/auth/refresh", response_model=AuthTokensResponse)
async def refresh_tokens(payload: RefreshRequest, request: Request):
    """Rotate a refresh token: new pair out, old row revoked. Reuse burns the session."""
    # Lazy imports keep the app bootable without optional deps installed.
    from app.core.exceptions import AppError
    from app.core.validators import validate_device_id
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    validate_device_id(payload.device_id)

    client_ip = request.client.host if request.client else "unknown"
    usage_service.check_rate_min(f"auth:{payload.device_id or client_ip}")

    from app.db.session import session_scope

    with session_scope() as session:
        return AuthTokensResponse(
            **auth_service.refresh_session(
                session, payload.refresh_token, payload.device_id
            )
        )


@router.post("/auth/logout", status_code=204)
async def logout_device(payload: LogoutRequest, request: Request):
    """Revoke this device's refresh token(s). Idempotent: always 204 when authed."""
    # Lazy imports keep the app bootable without optional deps installed.
    from app.core.exceptions import AppError
    from app.core.validators import validate_device_id
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)
    validate_device_id(payload.device_id)

    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)

    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(
            session, auth_service.verify_access_token(token)
        )
        auth_service.logout_device(session, user.id, payload.device_id)
    return None


@router.post("/auth/logout-all", status_code=204)
async def logout_everywhere(request: Request):
    """Revoke all of the user's refresh tokens on every device. Always 204 when authed."""
    # Lazy imports keep the app bootable without optional deps installed.
    from app.core.exceptions import AppError
    from app.services import auth_service, usage_service

    if not settings.DATABASE_URL:
        raise AppError("Account service is not configured", status_code=501)

    token = auth_service.extract_bearer(request.headers.get("authorization"))
    if not token:
        raise AppError("Missing bearer token", status_code=401)

    client_ip = request.client.host if request.client else "unknown"
    usage_service.check_rate_min(f"auth:{client_ip}")

    from app.db.session import session_scope

    with session_scope() as session:
        user = usage_service.resolve_user(
            session, auth_service.verify_access_token(token)
        )
        auth_service.logout_all(session, user.id)
    return None
