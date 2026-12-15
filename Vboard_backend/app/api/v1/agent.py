from fastapi import APIRouter, BackgroundTasks, HTTPException, Request, status
from loguru import logger

from app.core.config import settings
from app.core.exceptions import InvalidRequestError
from app.core.validators import (
    parse_languages,
    sanitize_app,
    validate_device_id,
)
from app.schemas.agent import AgentRequest, AgentResponse
from app.services import agent_service

router = APIRouter()
agent_router = router


@router.post("/agent", response_model=AgentResponse)
async def handle_agent(
    payload: AgentRequest,
    request: Request,
    background_tasks: BackgroundTasks,
) -> AgentResponse:
    """Handle text cleanup and translation requests."""
    try:
        validate_device_id(payload.device_id)
    except InvalidRequestError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail=str(exc),
        )

    if len(payload.content) > 10000:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail="Content exceeds 10000 characters limit",
        )

    if not payload.content or not payload.content.strip():
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail="Nothing to process",
        )

    parsed_languages = parse_languages(payload.languages)
    languages_str = ",".join(parsed_languages) if parsed_languages else None

    # Accounts gate: skipped entirely when AUTH_REQUIRED=false.
    # Lazy imports keep the app bootable without jwt/sqlalchemy installed.
    cleanup_ctx = None
    if settings.AUTH_REQUIRED:
        from app.core.exceptions import AppError
        from app.services import auth_service, usage_service

        token = auth_service.extract_bearer(request.headers.get("authorization"))
        if not token:
            raise AppError("Missing bearer token", status_code=401)
        cleanup_ctx = usage_service.precheck_cleanup(
            auth_service.verify_access_token(token), len(payload.content)
        )

    res = await agent_service.cleanup_branch(
        payload.content, languages=languages_str, app=sanitize_app(payload.app)
    )

    if not res.text or not res.text.strip():
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY,
            detail="LLM produced empty text",
        )

    # Counts-only write after a successful cleanup; runs after the response.
    if cleanup_ctx is not None:
        from app.services import usage_service

        background_tasks.add_task(
            usage_service.record_cleanup, cleanup_ctx.user_id, len(payload.content)
        )

    # Privacy requirement: log numerical metrics only, never user content or output
    logger.info(
        "Agent endpoint completed: timing_ms={:.2f}, status_code=200",
        res.elapsed_ms,
    )

    return AgentResponse(
        text=res.text,
    )
