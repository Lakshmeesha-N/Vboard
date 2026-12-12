"""Startup DB health reporting. Read-only probes, numerics only.

Nothing here prints DATABASE_URL, hosts, passwords, or any secret:
failures are reported as exception type names only (driver messages
routinely embed connection details).
"""

from __future__ import annotations

from pathlib import Path
from typing import Optional

EXPECTED_TABLES = ("users", "devices", "refresh_tokens", "usage_daily")

_BACKEND_DIR = Path(__file__).resolve().parent.parent.parent


def check_db() -> tuple[bool, str]:
    """Return (True, "ok") if a query succeeds, else (False, <error type>)."""
    from sqlalchemy import create_engine, text

    from app.core.config import settings

    if not settings.DATABASE_URL:
        return False, "not_configured"
    engine = create_engine(settings.DATABASE_URL, pool_pre_ping=True)
    try:
        with engine.connect() as conn:
            conn.execute(text("SELECT 1"))
        return True, "ok"
    except Exception as exc:  # noqa: BLE001 — type name only, never the message
        return False, type(exc).__name__
    finally:
        engine.dispose()


def alembic_status() -> tuple[Optional[str], Optional[str]]:
    """Return (current_revision, head_revision); each None when unavailable."""
    from alembic.config import Config
    from alembic.migration import MigrationContext
    from alembic.script import ScriptDirectory
    from sqlalchemy import create_engine

    from app.core.config import settings

    head: Optional[str] = None
    try:
        cfg = Config()
        cfg.set_main_option(
            "script_location", str(_BACKEND_DIR / "alembic")
        )
        script = ScriptDirectory.from_config(cfg)
        # get_current_heads() is new in Alembic 1.16; fall back for older.
        get_heads = getattr(script, "get_current_heads", None) or script.get_heads
        heads = get_heads()
        head = heads[0] if heads else None
    except Exception:
        head = None

    current: Optional[str] = None
    if settings.DATABASE_URL:
        engine = create_engine(settings.DATABASE_URL, pool_pre_ping=True)
        try:
            with engine.connect() as conn:
                context = MigrationContext.configure(conn)
                current = context.get_current_heads()
                current = current[0] if current else None
        except Exception:
            current = None
        finally:
            engine.dispose()
    return current, head


def tables_check() -> tuple[list[str], list[str]]:
    """Return (present, missing) for EXPECTED_TABLES. Missing DB -> all missing."""
    from sqlalchemy import create_engine, inspect

    from app.core.config import settings

    if not settings.DATABASE_URL:
        return [], list(EXPECTED_TABLES)
    engine = create_engine(settings.DATABASE_URL, pool_pre_ping=True)
    try:
        with engine.connect() as conn:
            have = set(inspect(conn).get_table_names())
    except Exception:
        return [], list(EXPECTED_TABLES)
    finally:
        engine.dispose()
    present = [t for t in EXPECTED_TABLES if t in have]
    missing = [t for t in EXPECTED_TABLES if t not in have]
    return present, missing
