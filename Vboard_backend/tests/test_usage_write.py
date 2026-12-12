"""record_voice/record_cleanup write-path tests: temp SQLite DB, no network.

Regression test for the fresh-day None-counter TypeError: SQLAlchemy
column defaults materialize only at flush, so `row.words += n` on a
newly added row raised TypeError and rolled back — nothing was ever saved.
"""

import pytest
from sqlalchemy import create_engine

from app.core.config import settings
from app.db.models import Base, Device, UsageDaily, User
from app.db.session import close_db, init_db
from app.services import usage_service


@pytest.fixture
def db(monkeypatch):
    """Isolated SQLite DB per test; never touches the dev Postgres."""
    from app.db import session as session_mod

    close_db()
    url = "sqlite:///:memory:"
    monkeypatch.setattr(settings, "DATABASE_URL", url)
    init_db(url)
    engine = session_mod._engine
    Base.metadata.create_all(engine)
    yield url
    close_db()


def _user(public_id="usr_write1"):
    from app.db.session import session_scope

    with session_scope() as session:
        session.add(User(public_id=public_id, plan="free"))
        session.flush()
        return session.query(User).filter_by(public_id=public_id).one().id


def _row(user_id):
    from app.db.session import session_scope

    with session_scope() as session:
        return (
            session.query(UsageDaily).filter_by(user_id=user_id).one_or_none()
        )


def test_record_voice_fresh_day_saves_counts(db):
    """Fresh user-day row must persist words + audio (was: TypeError, rollback)."""
    uid = _user()
    usage_service.record_voice(uid, 10, 2.5, "dev-1")

    row = _row(uid)
    assert row is not None
    assert row.words == 10
    assert row.audio_seconds == 2.5


def test_record_voice_accumulates_same_day(db):
    """Second write same day adds to the existing row."""
    uid = _user()
    usage_service.record_voice(uid, 10, 2.5, "dev-1")
    usage_service.record_voice(uid, 5, 1.5, "dev-1")

    row = _row(uid)
    assert row is not None
    assert row.words == 15
    assert row.audio_seconds == 4.0


def test_record_voice_registers_device(db):
    """Device row is created/bound on voice write."""
    from app.db.session import session_scope

    uid = _user()
    usage_service.record_voice(uid, 3, 1.0, "dev-9")

    with session_scope() as session:
        dev = session.query(Device).filter_by(device_id="dev-9").one_or_none()
        assert dev is not None
        assert dev.user_id == uid


def test_record_cleanup_fresh_day_saves_counts(db):
    """Fresh user-day row must persist cleanups (was: TypeError, rollback)."""
    uid = _user()
    usage_service.record_cleanup(uid, 50)

    row = _row(uid)
    assert row is not None
    assert row.cleanups == 1
    assert row.cleanup_chars == 50


def test_error_location_has_no_values():
    """Location string carries file:line + func only — never values."""
    secret = "sekrit-value-12345"
    try:
        raise ValueError(secret)
    except ValueError as exc:
        loc = usage_service._error_location(exc)

    assert secret not in loc
    assert " in " in loc
    assert ":" in loc
