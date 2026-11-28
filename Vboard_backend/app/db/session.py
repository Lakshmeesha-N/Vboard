"""Sync SQLAlchemy engine/session. No-op when DATABASE_URL is unset (AUTH off)."""

from __future__ import annotations

from contextlib import contextmanager
from typing import Iterator

from sqlalchemy import create_engine
from sqlalchemy.orm import Session, sessionmaker

_engine = None
_session_factory: sessionmaker | None = None


def init_db(database_url: str | None) -> None:
    """Create engine/factory once. None/empty URL = DB disabled (current APK path)."""
    global _engine, _session_factory
    if not database_url or _engine is not None:
        return
    _engine = create_engine(database_url, pool_pre_ping=True)
    _session_factory = sessionmaker(
        bind=_engine, autoflush=False, expire_on_commit=False
    )


def close_db() -> None:
    global _engine, _session_factory
    if _engine is not None:
        _engine.dispose()
    _engine = None
    _session_factory = None


def get_db_session() -> Iterator[Session]:
    """FastAPI dependency. Raises only when a route actually needs the DB."""
    if _session_factory is None:
        raise RuntimeError("Database is not configured (DATABASE_URL unset)")
    session = _session_factory()
    try:
        yield session
        session.commit()
    except Exception:
        session.rollback()
        raise
    finally:
        session.close()


@contextmanager
def session_scope() -> Iterator[Session]:
    """Short-lived session for gates + background writes (no FastAPI Depends)."""
    if _session_factory is None:
        raise RuntimeError("Database is not configured (DATABASE_URL unset)")
    session = _session_factory()
    try:
        yield session
        session.commit()
    except Exception:
        session.rollback()
        raise
    finally:
        session.close()
