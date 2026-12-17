"""WS /v1/stream voice-sample hook tests.

Fake provider + fake storage client + temp-file SQLite (shared across
threads: TestClient runs the app in a portal thread and the sample save
runs in a threadpool thread). No network.
"""

import io
import threading
import wave
from datetime import datetime, timedelta, timezone
from unittest.mock import AsyncMock, patch

import jwt
import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from app.core.config import settings
from app.db.models import Base, User, VoiceSample
from app.db.session import close_db, init_db
from app.main import app
from app.services import storage_service, usage_service
from tests.test_storage_service import FakeStorageClient
from tests.test_stream_route import LOUD_CHUNK, FakeStreamProvider, make_action_result

TEST_SECRET = "test-only-secret-minimum-32-bytes-long"


@pytest.fixture
def db(tmp_path, monkeypatch):
    """Temp-file SQLite (shared across threads) + token config."""
    from app.db import session as session_mod

    close_db()
    db_file = tmp_path / "stream_voice.sqlite3"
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


@pytest.fixture
def save_done(monkeypatch):
    """Event set when a background save finishes (saved or skipped)."""
    done = threading.Event()
    real = storage_service.save_voice_sample

    def wrapper(*args, **kwargs):
        try:
            return real(*args, **kwargs)
        finally:
            done.set()

    monkeypatch.setattr(storage_service, "save_voice_sample", wrapper)
    return done


def _add_user(public_id="usr_s1", consent=True):
    from app.db.session import session_scope

    with session_scope() as session:
        user = User(public_id=public_id, plan="free", training_consent=consent)
        session.add(user)
        session.flush()
        return user.id


def _token(public_id="usr_s1"):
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


def start_frame(**overrides):
    frame = {
        "type": "start",
        "device_id": "test-device-1",
        "languages": "Kannada",
        "box_text": "old text",
        "app": "Gmail",
    }
    frame.update(overrides)
    return frame


def run_stream(overrides=None, provider=None):
    provider = provider or FakeStreamProvider()
    received = []
    with (
        patch("app.api.v1.stream.get_stt_provider", return_value=provider),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=make_action_result()),
        ),
    ):
        client = TestClient(app)
        headers = {"Authorization": f"Bearer {_token()}"}
        with client.websocket_connect("/v1/stream", headers=headers) as ws:
            ws.send_json(start_frame(**(overrides or {})))
            for _ in range(12):
                ws.send_bytes(LOUD_CHUNK)
            ws.send_json({"type": "end"})
            while True:
                try:
                    frame = ws.receive_json()
                except Exception:  # noqa: BLE001 -- server closed
                    break
                received.append(frame)
                if frame["type"] in ("final", "error"):
                    break
    return received, provider


def _assert_final_ok(received):
    final = received[-1]
    assert final["type"] == "final"
    assert set(final.keys()) == {"type", "action", "note", "cut"}
    assert final["action"]["action"] == "insert"
    assert final["note"] is None
    assert final["cut"] is False


def test_saved_with_consent_and_valid_wav(db, fake_client, save_done):
    """Consent ON: PCM saved as a playable WAV (mono/16-bit/provider rate)."""
    _add_user(consent=True)
    received, _ = run_stream({"is_password_field": False})
    _assert_final_ok(received)
    assert save_done.wait(timeout=5)

    assert len(fake_client.puts) == 1
    _, key, _, content_type = fake_client.puts[0]
    assert content_type == "audio/wav"
    with wave.open(io.BytesIO(fake_client.objects[key]), "rb") as wf:
        assert wf.getnchannels() == 1
        assert wf.getsampwidth() == 2
        assert wf.getframerate() == 16000  # fake provider has no rate attr
        assert wf.getnframes() == 12 * 800  # 12 chunks x 1600 bytes / 2

    rows = _rows()
    assert len(rows) == 1
    assert rows[0].transcript == "hello"
    assert rows[0].cleaned_text == "hello"  # insert -> action.text
    assert rows[0].language == "Kannada"
    assert rows[0].app == "Gmail"


def test_old_start_frame_without_field_still_saves(db, fake_client, save_done):
    """No is_password_field key (old clients): treated as False, saved."""
    _add_user(consent=True)
    received, _ = run_stream()
    _assert_final_ok(received)
    assert save_done.wait(timeout=5)
    assert len(fake_client.puts) == 1
    assert len(_rows()) == 1


def test_nothing_saved_without_consent(db, fake_client, save_done):
    _add_user(consent=False)
    received, _ = run_stream({"is_password_field": False})
    _assert_final_ok(received)
    assert save_done.wait(timeout=5)
    assert fake_client.puts == []
    assert _rows() == []


def test_nothing_saved_for_password_or_garbage(db, fake_client, save_done):
    """True and garbage values block saving; the stream is never rejected."""
    _add_user(consent=True)
    for value in (True, "true", "yes", "1", "{}", 123):
        save_done.clear()
        received, _ = run_stream({"is_password_field": value})
        _assert_final_ok(received)
        assert save_done.wait(timeout=5)
        assert fake_client.puts == []
        assert _rows() == []


class BlockingClient(FakeStorageClient):
    """put_object blocks until released — proves the save is off-loop."""

    def __init__(self):
        super().__init__()
        self.entered = threading.Event()
        self.release = threading.Event()

    def put_object(self, Bucket, Key, Body, ContentType=None):
        self.entered.set()
        self.release.wait(timeout=10)
        return super().put_object(Bucket, Key, Body, ContentType=ContentType)


def test_final_and_close_arrive_while_upload_blocked(db, fake_client, save_done,
                                                     monkeypatch):
    """Final frame + websocket close must not wait for the upload."""
    _add_user(consent=True)
    blocking = BlockingClient()
    monkeypatch.setattr(storage_service, "_client", blocking)
    provider = FakeStreamProvider()
    received = []
    try:
        with (
            patch("app.api.v1.stream.get_stt_provider", return_value=provider),
            patch(
                "app.services.action_service.process",
                new=AsyncMock(return_value=make_action_result()),
            ),
        ):
            client = TestClient(app)
            headers = {"Authorization": f"Bearer {_token()}"}
            with client.websocket_connect("/v1/stream", headers=headers) as ws:
                ws.send_json(start_frame(is_password_field=False))
                for _ in range(12):
                    ws.send_bytes(LOUD_CHUNK)
                ws.send_json({"type": "end"})
                while True:
                    frame = ws.receive_json()
                    received.append(frame)
                    if frame["type"] == "final":
                        break
                _assert_final_ok(received)
                # Upload is in progress in the background...
                assert blocking.entered.wait(timeout=5)
                # ...yet the server still closes the socket promptly.
                with pytest.raises(WebSocketDisconnect):
                    ws.receive_json()
    finally:
        blocking.release.set()

    assert save_done.wait(timeout=5)
    assert len(_rows()) == 1


def test_storage_failure_does_not_affect_stream(db, fake_client, save_done):
    _add_user(consent=True)
    fake_client.fail_put = True
    received, _ = run_stream({"is_password_field": False})
    _assert_final_ok(received)
    assert save_done.wait(timeout=5)
    assert fake_client.puts == []
    assert _rows() == []
