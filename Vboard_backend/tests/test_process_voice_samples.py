"""POST /v1/process voice-sample hook tests.

Fake STT/LLM (no network), fake storage client, temp SQLite DB.
Background save must run only with consent + non-password field, and
the response body must stay exactly {action, note}.
"""

from datetime import datetime, timedelta, timezone
from unittest.mock import AsyncMock, patch

import httpx
import jwt
import pytest

from app.core.config import settings
from app.core.validators import parse_is_password_field
from app.db.models import Base, User, VoiceSample
from app.db.session import close_db, init_db
from app.main import app
from app.services import storage_service, usage_service
from app.services.action_service import Action, ActionResult
from app.services.stt_service import TranscriptionResult
from tests.test_audio import create_in_memory_wav
from tests.test_storage_service import FakeStorageClient

TEST_SECRET = "test-only-secret-minimum-32-bytes-long"


def _action_result(action="insert", text="default text"):
    return ActionResult(
        action=Action(
            action=action,
            text=text,
            find="x" if action == "replace" else "",
            which="last",
        ),
        used_fallback=False,
        fallback_reason=None,
        elapsed_ms=10.0,
        prompt_tokens=20,
        completion_tokens=10,
        cached_tokens=0,
        reasoning_tokens=0,
    )


@pytest.fixture
def db(tmp_path, monkeypatch):
    """Isolated SQLite DB + signed-token config; clears rate-limit window.

    Temp-file DB (not :memory:): sync BackgroundTasks run in a threadpool
    thread, and an in-memory SQLite DB is per-thread — the background
    thread would see an empty database (OperationalError: no such table).
    A file DB is shared by all threads (same pattern as test_db_health).
    """
    from app.db import session as session_mod

    close_db()
    db_file = tmp_path / "process_voice.sqlite3"
    url = "sqlite:///" + str(db_file).replace("\\", "/")
    monkeypatch.setattr(settings, "DATABASE_URL", url)
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    monkeypatch.setattr(settings, "AUTH_REQUIRED", True)
    init_db(url)
    Base.metadata.create_all(session_mod._engine)
    usage_service._hits.clear()
    yield url
    usage_service._hits.clear()
    close_db()


@pytest.fixture
def fake_client(monkeypatch):
    fake = FakeStorageClient()
    monkeypatch.setattr(storage_service, "_client", fake)
    monkeypatch.setattr(settings, "STORAGE_BUCKET", "test-bucket")
    monkeypatch.setattr(settings, "STORAGE_ENDPOINT", "https://example.invalid")
    monkeypatch.setattr(settings, "STORAGE_KEY", "test-key")
    monkeypatch.setattr(settings, "STORAGE_SECRET", "test-secret")
    return fake


@pytest.fixture(autouse=True)
def mock_pipeline():
    transcript = TranscriptionResult(
        transcript="raw words", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=transcript),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=_action_result()),
        ) as mock_action,
    ):
        yield mock_action


def _add_user(public_id="usr_p1", consent=True):
    from app.db.session import session_scope

    with session_scope() as session:
        user = User(
            public_id=public_id, plan="free", training_consent=consent
        )
        session.add(user)
        session.flush()
        return user.id


def _token(public_id="usr_p1"):
    return jwt.encode(
        {
            "sub": public_id,
            "exp": datetime.now(timezone.utc) + timedelta(minutes=60),
        },
        TEST_SECRET,
        algorithm="HS256",
    )


def _rows():
    from app.db.session import session_scope

    with session_scope() as session:
        return session.query(VoiceSample).all()


async def _post(data=None, authorization=True):
    wav = create_in_memory_wav(sample_rate=16000, duration_s=1.0)
    headers = {}
    if authorization:
        headers["Authorization"] = f"Bearer {_token()}"
    files = {"audio": ("audio.wav", wav, "audio/wav")}
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        return await client.post(
            "/v1/process", files=files, data=data or {}, headers=headers
        )


def _assert_slim_ok(resp):
    assert resp.status_code == 200
    body = resp.json()
    assert set(body.keys()) == {"action", "note"}
    assert body["action"] == {
        "action": "insert",
        "text": "default text",
        "find": "",
        "which": "last",
    }
    assert body["note"] is None


def test_parse_is_password_field_fail_safe():
    """Only explicit false returns False; everything else blocks saving."""
    for value in (False, "false", "False", "FALSE", " false ", "0", " 0 "):
        assert parse_is_password_field(value) is False
    for value in (True, "true", "yes", "1", "{}", "", None, 0, 1, {}, []):
        assert parse_is_password_field(value) is True


@pytest.mark.asyncio
async def test_saved_with_consent(db, fake_client):
    """Consent ON + is_password_field=false: saved, response unchanged."""
    _add_user(consent=True)
    resp = await _post(
        data={
            "is_password_field": "false",
            "languages": "English",
            "app": "Gmail",
            "context_text": "box text must not be stored",
        }
    )
    _assert_slim_ok(resp)
    assert len(fake_client.puts) == 1
    rows = _rows()
    assert len(rows) == 1
    assert rows[0].transcript == "raw words"
    assert rows[0].cleaned_text == "default text"  # insert -> action.text
    assert rows[0].language == "English"
    assert rows[0].app == "Gmail"
    assert "box text" not in rows[0].transcript


@pytest.mark.asyncio
async def test_old_request_without_field_still_saves(db, fake_client):
    """No is_password_field from the client (old app): treated as False."""
    _add_user(consent=True)
    resp = await _post(data={})
    _assert_slim_ok(resp)
    assert len(fake_client.puts) == 1
    assert len(_rows()) == 1


@pytest.mark.asyncio
async def test_nothing_saved_without_consent(db, fake_client):
    _add_user(consent=False)
    resp = await _post(data={"is_password_field": "false"})
    _assert_slim_ok(resp)
    assert fake_client.puts == []
    assert _rows() == []


@pytest.mark.asyncio
async def test_nothing_saved_for_password_or_garbage(db, fake_client):
    """'true' and garbage values all block saving; voice still works."""
    _add_user(consent=True)
    for value in ("true", "yes", "1", "{}"):
        resp = await _post(data={"is_password_field": value})
        _assert_slim_ok(resp)
        assert fake_client.puts == []
        assert _rows() == []


@pytest.mark.asyncio
async def test_replace_cleaned_text_is_none(db, fake_client, mock_pipeline):
    """cleaned_text: insert/rewrite use action.text; replace passes None."""
    mock_pipeline.return_value = _action_result(action="replace", text="repl")
    mock_pipeline.return_value.action.find = "old"
    _add_user(consent=True)
    resp = await _post(data={"context_text": "old text"})
    assert resp.status_code == 200
    rows = _rows()
    assert len(rows) == 1
    assert rows[0].cleaned_text is None


@pytest.mark.asyncio
async def test_storage_failure_still_returns_200(db, fake_client):
    _add_user(consent=True)
    fake_client.fail_put = True
    resp = await _post(data={"is_password_field": "false"})
    _assert_slim_ok(resp)
    assert _rows() == []


@pytest.mark.asyncio
async def test_no_save_when_auth_not_required(db, fake_client, monkeypatch):
    """AUTH_REQUIRED=false: no user context, nothing saved, 200 unchanged."""
    monkeypatch.setattr(settings, "AUTH_REQUIRED", False)
    _add_user(consent=True)
    resp = await _post(data={"is_password_field": "false"}, authorization=False)
    _assert_slim_ok(resp)
    assert fake_client.puts == []
    assert _rows() == []
