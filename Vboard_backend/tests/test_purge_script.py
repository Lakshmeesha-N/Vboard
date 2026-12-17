"""Retention purge script tests: real main() against a scratch file DB.

No network: storage is the fake client from test_storage_service.
"""

from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.core.config import settings
from app.db.models import Base, User, VoiceSample
from app.db.session import close_db, init_db
from app.services import storage_service
from scripts.purge_voice_samples import main
from tests.test_storage_service import FakeStorageClient


@pytest.fixture
def env(tmp_path, monkeypatch):
    """Temp-file DB (script init/closes its own engine) + fake storage."""
    from app.db import session as session_mod

    close_db()
    db_file = tmp_path / "purge.sqlite3"
    url = "sqlite:///" + str(db_file).replace("\\", "/")
    monkeypatch.setattr(settings, "DATABASE_URL", url)
    monkeypatch.setattr(settings, "STORAGE_ENDPOINT", "https://example.invalid")
    monkeypatch.setattr(settings, "STORAGE_BUCKET", "test-bucket")
    monkeypatch.setattr(settings, "STORAGE_KEY", "test-key")
    monkeypatch.setattr(settings, "STORAGE_SECRET", "test-secret")
    init_db(url)
    Base.metadata.create_all(session_mod._engine)
    fake = FakeStorageClient()
    monkeypatch.setattr(storage_service, "_client", fake)
    yield url, fake
    close_db()


def _seed(url, fake):
    from app.db.session import session_scope

    with session_scope() as session:
        user = User(public_id="usr_purge1", plan="free", training_consent=True)
        session.add(user)
        session.flush()
        uid = user.id
    now = datetime.now(timezone.utc)
    rows = [
        ("users/usr_purge1/recent.wav", now - timedelta(days=89)),
        ("users/usr_purge1/edge.wav", now - timedelta(days=90, hours=-1)),
        ("users/usr_purge1/old.wav", now - timedelta(days=91)),
    ]
    with session_scope() as session:
        for path, created in rows:
            session.add(
                VoiceSample(
                    user_id=uid,
                    storage_path=path,
                    transcript="t",
                    created_at=created,
                )
            )
            fake.objects[path] = b"audio"


def _paths(url):
    """Read paths via a fresh engine (script closes the app engine)."""
    engine = create_engine(url)
    try:
        with Session(engine) as session:
            return {
                r.storage_path for r in session.query(VoiceSample).all()
            }
    finally:
        engine.dispose()


def test_purge_script_keeps_recent_removes_old_and_reruns_safely(env, capsys):
    url, fake = env
    _seed(url, fake)

    assert main() == 0
    out = capsys.readouterr().out
    assert "deleted_files: 1" in out
    assert "deleted_rows: 1" in out
    assert "failed: 0" in out
    assert _paths(url) == {
        "users/usr_purge1/recent.wav",
        "users/usr_purge1/edge.wav",
    }
    assert "users/usr_purge1/old.wav" not in fake.objects

    # Second run: nothing left to purge, still exits 0.
    assert main() == 0
    out = capsys.readouterr().out
    assert "deleted_files: 0" in out
    assert "deleted_rows: 0" in out
    assert len(_paths(url)) == 2


def test_purge_script_missing_storage_exits_nonzero(env, monkeypatch):
    url, _fake = env
    monkeypatch.setattr(settings, "STORAGE_SECRET", None)
    with pytest.raises(SystemExit):
        main()


def test_purge_script_missing_database_url_exits_nonzero(monkeypatch):
    monkeypatch.setattr(settings, "DATABASE_URL", None)
    with pytest.raises(SystemExit):
        main()
