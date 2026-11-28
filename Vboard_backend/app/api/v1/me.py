"""GET/PATCH/DELETE /v1/me — account self-service. Always requires the access JWT."""

from fastapi import APIRouter, Request

from app.core.config import settings
from app.schemas.me import MeNameUpdate, MeResponse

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
