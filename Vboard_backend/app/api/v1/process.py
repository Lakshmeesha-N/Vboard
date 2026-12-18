import asyncio
import time
from typing import Optional

from fastapi import (
    APIRouter,
    BackgroundTasks,
    File,
    Form,
    HTTPException,
    Request,
    UploadFile,
    status,
)
from loguru import logger

from app.core.config import settings
from app.core.exceptions import AppError
from app.core.validators import (
    parse_is_password_field,
    parse_languages,
    safe_device_label,
    sanitize_app,
    validate_context_text,
    validate_device_id,
)
from app.schemas.process import ActionModel, ProcessResponse
from app.services import pipeline

router = APIRouter()

# Total budget for guardrail + STT + LLM. Exceeding it returns 504.
PROCESS_TIMEOUT_S = 240.0


@router.post("/process", response_model=ProcessResponse)
async def process_audio(
    request: Request,
    background_tasks: BackgroundTasks,
    audio: UploadFile = File(..., description="16-bit PCM mono WAV audio file"),
    languages: Optional[str] = Form(None),
    context_text: Optional[str] = Form(None),
    device_id: Optional[str] = Form(None),
    app: Optional[str] = Form(None, description="Source app name, e.g. Gmail"),
    is_password_field: Optional[str] = Form(
        None, description="Client password-field flag; gates sample saving only"
    ),
) -> ProcessResponse:
    """Thin HTTP endpoint for speech processing."""
    # Accounts gate FIRST when required: reject unauthenticated callers
    # before reading the upload body. Skipped entirely when
    # AUTH_REQUIRED=false (current APK path). Lazy imports keep the app
    # bootable without jwt/sqlalchemy installed.
    voice_ctx = None
    if settings.AUTH_REQUIRED:
        from app.services import auth_service, usage_service

        token = auth_service.extract_bearer(request.headers.get("authorization"))
        if not token:
            raise AppError("Missing bearer token", status_code=401)
        voice_ctx = usage_service.precheck_voice(
            auth_service.verify_access_token(token)
        )

    read_start = time.perf_counter()
    wav_bytes = await audio.read(settings.MAX_AUDIO_BYTES + 1)
    read_ms = (time.perf_counter() - read_start) * 1000.0

    # Fixed placeholder until validate_device_id below passes; raw input
    # must never reach the logs.
    device_log = safe_device_label(device_id)

    if len(wav_bytes) > settings.MAX_AUDIO_BYTES:
        max_mb = settings.MAX_AUDIO_BYTES // (1024 * 1024)
        logger.warning(
            "Rejecting audio: reason=size_limit bytes={} limit_bytes={} device={}",
            len(wav_bytes),
            settings.MAX_AUDIO_BYTES,
            device_log,
        )
        raise HTTPException(
            status_code=status.HTTP_413_CONTENT_TOO_LARGE,
            detail=f"Audio payload exceeds maximum size limit of {max_mb} MB",
        )
    if not wav_bytes:
        logger.warning(
            "Rejecting audio: reason=empty_payload device={}",
            device_log,
        )
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Audio payload is empty",
        )

    validate_device_id(device_id)
    validate_context_text(context_text)
    parsed_langs = parse_languages(languages)
    # Sanitized label (or None = treated as empty downstream). Never an
    # error, so old clients keep working.
    app_label = sanitize_app(app)
    # Absent field (old clients) = not a password field. A present value
    # is fail-safe: only an explicit false means "not a password field".
    # This gates sample saving only — never voice processing.
    password_field = (
        False
        if is_password_field is None
        else parse_is_password_field(is_password_field)
    )

    try:
        result = await asyncio.wait_for(
            pipeline.run(
                wav_bytes,
                languages=parsed_langs,
                read_ms=read_ms,
                context_text=context_text or "",
                app=app_label,
            ),
            timeout=PROCESS_TIMEOUT_S,
        )
    except asyncio.TimeoutError:
        raise AppError("Speech processing timed out", status_code=504) from None

    # Counts-only write after the result exists; runs after the response.
    if voice_ctx is not None:
        from app.services import storage_service, usage_service

        background_tasks.add_task(
            usage_service.record_voice,
            voice_ctx.user_id,
            usage_service.count_words(result.transcript),
            result.audio_duration_ms / 1000.0,
            device_id,
        )
        # Opt-in voice sample (consent/password rules enforced inside
        # save_voice_sample at save time). context_text is never passed.
        cleaned_text = (
            result.action.text
            if result.action is not None
            and result.action.action in ("insert", "rewrite")
            else None
        )
        background_tasks.add_task(
            storage_service.save_voice_sample,
            voice_ctx.user_id,
            wav_bytes,
            result.transcript,
            cleaned_text,
            parsed_langs,
            app_label,
            password_field,
        )

    # Always log timing numbers with device_id (numbers and reason codes only)
    t = result.timings_ms
    action_type = result.action.action if result.action else "none"
    logger.info(
        "Timings for device {}: read_ms={:.2f}, guardrail_ms={:.2f}, "
        "stt_ms={:.2f}, spark_ms={:.2f}, total_ms={:.2f}, "
        "action_type={}, used_fallback={}, fallback_reason={}, "
        "prompt_tokens={}, completion_tokens={}, cached_tokens={}, "
        "reasoning_tokens={}",
        device_log,
        t.get("read_ms", 0.0),
        t.get("guardrail_ms", 0.0),
        t.get("stt_ms", 0.0),
        t.get("spark_ms", 0.0),
        t.get("total_ms", 0.0),
        action_type,
        result.used_fallback,
        result.fallback_reason or "none",
        result.prompt_tokens,
        result.completion_tokens,
        result.cached_tokens,
        result.reasoning_tokens,
    )

    # Slim response: action + note only. Timings/fallback details stay
    # in the server logs above (numbers and reason codes only).
    action_model = None
    if result.action is not None:
        action_model = ActionModel(
            action=result.action.action,
            text=result.action.text,
            find=result.action.find,
            which=result.action.which,
        )

    return ProcessResponse(
        action=action_model,
        note=result.fallback_reason,
    )
