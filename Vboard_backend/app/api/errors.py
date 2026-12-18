from fastapi import FastAPI, Request, status
from fastapi.responses import JSONResponse
from loguru import logger

from app.core.exceptions import AppError, MetaApiError, UsageLimitedError


def register_exception_handlers(app: FastAPI) -> None:
    """Register centralized application exception handlers on FastAPI app."""

    @app.exception_handler(UsageLimitedError)
    async def usage_limited_handler(
        request: Request, exc: UsageLimitedError
    ) -> JSONResponse:
        # Quota shape is {"error": {...}}, unlike the {"detail": ...} shape
        # used by every other error. Log numerics only, never user content.
        logger.warning(
            "Quota exceeded: path={} status=429 error={}: {}",
            request.url.path,
            type(exc).__name__,
            str(exc),
        )
        return JSONResponse(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            content={"error": {"code": "LIMIT_EXCEEDED", "message": str(exc)}},
        )

    @app.exception_handler(AppError)
    async def app_error_handler(request: Request, exc: AppError) -> JSONResponse:
        # Exact failure reason for the server log. AppError messages are
        # fixed templates with numerics only (sizes, rates, durations) —
        # never audio, transcripts, or user text — so str(exc) is safe.
        logger.warning(
            "Request failed: path={} status={} error={}: {}",
            request.url.path,
            exc.status_code,
            type(exc).__name__,
            str(exc),
        )
        return JSONResponse(
            status_code=exc.status_code,
            content={"detail": str(exc)},
        )

    @app.exception_handler(MetaApiError)
    async def meta_api_error_handler(
        request: Request, exc: MetaApiError
    ) -> JSONResponse:
        # Log the exact failure reason server-side, but show the client a
        # correct, safe category message — never raw upstream text.
        logger.error(
            "Meta STT failed: path={} error={}: {}",
            request.url.path,
            type(exc).__name__,
            str(exc),
        )
        lowered = str(exc).lower()
        if "not initialized" in lowered:
            detail = "Speech-to-text service is unavailable right now"
        elif "timeout" in lowered:
            detail = "Speech-to-text service timed out. Please try again."
        elif "connection error" in lowered:
            detail = "Could not connect to speech-to-text service. Please try again."
        else:
            detail = "Meta speech-to-text service error"
        return JSONResponse(
            status_code=status.HTTP_502_BAD_GATEWAY,
            content={"detail": detail},
        )

    @app.exception_handler(Exception)
    async def unhandled_exception_handler(
        request: Request, exc: Exception
    ) -> JSONResponse:
        # Log ONLY the exception class name to prevent leakage of text or audio
        logger.error(
            "Unhandled error: {} path={}",
            type(exc).__name__,
            request.url.path,
        )
        return JSONResponse(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            content={"detail": "Internal server error"},
        )
