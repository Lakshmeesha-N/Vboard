from contextlib import asynccontextmanager

from fastapi import FastAPI
from loguru import logger

from app.api.errors import register_exception_handlers
from app.api.v1.agent import agent_router
from app.api.v1.auth import auth_router
from app.api.v1.me import router as me_router
from app.api.v1.process import router as process_router
from app.api.v1.stream import router as stream_router
from app.services.llm_client import close_llm_client, init_llm_client
from app.services.meta_client import close_meta_client, init_meta_client


def _log_db_health() -> None:
    """Startup DB report. Never crashes startup; never prints secrets."""
    from app.core.config import settings as _settings
    from app.db import health as _health

    ok, detail = _health.check_db()
    if ok:
        logger.info("DB connection OK")
    else:
        # detail is an error TYPE name only — driver messages embed DSNs.
        logger.warning("DB connection FAILED: {}", detail)

    current, head = _health.alembic_status()
    logger.info("Alembic current revision: {}", current or "none")
    logger.info("Alembic head: {}", head or "unknown")
    if current is not None and head is not None:
        if current == head:
            logger.info("Migrations up to date")
        else:
            logger.warning("MIGRATIONS BEHIND")

    present, missing = _health.tables_check()
    if missing:
        logger.warning(
            "Tables present: {} | missing: {}",
            ",".join(present) if present else "none",
            ",".join(missing),
        )
    else:
        logger.info("Tables present: {}", ",".join(present))

    logger.info("AUTH_REQUIRED={}", _settings.AUTH_REQUIRED)


@asynccontextmanager
async def lifespan(app: FastAPI):
    await init_meta_client()
    await init_llm_client()
    # Lazy import: sqlalchemy is only needed when DATABASE_URL is configured.
    # No-op when unset, so the current APK keeps working without a database.
    from app.core.config import settings as _settings
    from app.db.session import close_db as _close_db
    from app.db.session import init_db as _init_db

    _init_db(_settings.DATABASE_URL)
    try:
        _log_db_health()
    except Exception as exc:  # noqa: BLE001 — health reporting must never crash boot
        logger.warning("DB health check failed: {}", type(exc).__name__)
    yield
    await close_llm_client()
    await close_meta_client()
    _close_db()


app = FastAPI(
    title="Vboard Backend",
    lifespan=lifespan,
)

register_exception_handlers(app)
app.include_router(process_router, prefix="/v1")
app.include_router(auth_router, prefix="/v1")
app.include_router(me_router, prefix="/v1")
app.include_router(stream_router, prefix="/v1")
app.include_router(agent_router, prefix="/v1")
