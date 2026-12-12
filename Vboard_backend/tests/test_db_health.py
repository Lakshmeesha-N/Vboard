"""DB health-probe tests: temp SQLite or bad URLs, no network, no secrets."""

import pytest

from app.core.config import settings
from app.db import health
from app.db.models import Base
from app.db.session import close_db, init_db


@pytest.fixture
def sqlite_db(monkeypatch, tmp_path):
    """File SQLite DB with all tables; never touches the dev Postgres."""
    from app.db import session as session_mod

    close_db()
    url = f"sqlite:///{tmp_path}/health.sqlite3"
    monkeypatch.setattr(settings, "DATABASE_URL", url)
    init_db(url)
    Base.metadata.create_all(session_mod._engine)
    yield url
    close_db()


def test_check_db_ok(sqlite_db):
    assert health.check_db() == (True, "ok")


def test_check_db_no_url(monkeypatch):
    monkeypatch.setattr(settings, "DATABASE_URL", None)
    ok, detail = health.check_db()
    assert ok is False
    assert detail == "not_configured"


def test_check_db_bad_path_returns_type_only(monkeypatch):
    """Unreachable DB reports the error type, never the driver message."""
    monkeypatch.setattr(
        settings, "DATABASE_URL", "sqlite:////nonexistent-dir-xyz/db.sqlite"
    )
    ok, detail = health.check_db()
    assert ok is False
    assert "nonexistent" not in detail
    assert "sqlite" not in detail.lower()


def test_tables_check_all_present(sqlite_db):
    present, missing = health.tables_check()
    assert missing == []
    assert set(present) == {"users", "devices", "refresh_tokens", "usage_daily"}


def test_tables_check_no_url(monkeypatch):
    monkeypatch.setattr(settings, "DATABASE_URL", None)
    present, missing = health.tables_check()
    assert present == []
    assert set(missing) == {"users", "devices", "refresh_tokens", "usage_daily"}


def test_alembic_head_known_no_current(sqlite_db):
    """Fresh DB has no version row; head resolves from the scripts dir."""
    current, head = health.alembic_status()
    assert current is None
    assert isinstance(head, str) and head
