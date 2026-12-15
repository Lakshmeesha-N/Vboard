"""Regression tests for the POST /v1/process security fixes.

1. app label sanitizing (process + stream + agent): filter to safe chars,
   trim, cap at 64, empty -> None, never an error.
2. device_id validated before logging: raw values never reach logs.
3. Auth before body when AUTH_REQUIRED=true: 401 without reading upload.
4. Overall 60s pipeline timeout -> 504 with no internals.
5. Usage-write failures: error log + consecutive-failure count, no raise.
"""

import asyncio
from unittest.mock import AsyncMock, patch

import httpx
import pytest
from fastapi.testclient import TestClient

from app.core.config import settings
from app.core.validators import (
    MAX_APP_LABEL_LENGTH,
    safe_device_label,
    sanitize_app,
)
from app.main import app
from app.services import usage_service
from app.services.action_service import Action, ActionResult
from app.services.llm_service import LLMResult
from app.services.stt_service import TranscriptionResult
from tests.test_audio import create_in_memory_wav
from tests.test_stream_route import (
    LOUD_CHUNK,
    FakeStreamProvider,
    make_action_result,
)


@pytest.fixture
def valid_wav() -> bytes:
    return create_in_memory_wav(sample_rate=16000, duration_s=1.0)


@pytest.fixture
def log_messages():
    """Capture loguru output for the duration of one test."""
    from loguru import logger

    msgs: list[str] = []
    hid = logger.add(lambda m: msgs.append(m.record["message"]), level="DEBUG")
    try:
        yield msgs
    finally:
        logger.remove(hid)


@pytest.fixture
def default_action():
    return ActionResult(
        action=Action(action="insert", text="default text", find="", which="last"),
        used_fallback=False,
        fallback_reason=None,
        elapsed_ms=10.0,
        prompt_tokens=20,
        completion_tokens=10,
        cached_tokens=0,
        reasoning_tokens=0,
    )


@pytest.fixture(autouse=True)
def reset_failure_counter():
    usage_service._consecutive_write_failures = 0
    yield
    usage_service._consecutive_write_failures = 0


# --- item 1: sanitize_app -------------------------------------------------


def test_sanitize_app_valid_labels_pass_through():
    assert sanitize_app("Gmail") == "Gmail"
    assert sanitize_app("  WhatsApp  ") == "WhatsApp"
    assert sanitize_app("my app 2.0_x-y") == "my app 2.0_x-y"


def test_sanitize_app_strips_unsafe_chars():
    assert sanitize_app("Gma<il>!!") == "Gmail"
    assert sanitize_app("<spoken>hi</spoken>") == "spokenhispoken"
    assert "<" not in sanitize_app("<b>x</b>")
    assert ">" not in sanitize_app("<b>x</b>")


def test_sanitize_app_empty_or_nonstr_is_none():
    assert sanitize_app(None) is None
    assert sanitize_app(123) is None
    assert sanitize_app("   ") is None
    assert sanitize_app("!!!<>") is None


def test_sanitize_app_caps_length():
    assert sanitize_app("x" * 200) == "x" * MAX_APP_LABEL_LENGTH
    assert MAX_APP_LABEL_LENGTH == 64


@pytest.mark.asyncio
async def test_process_app_injection_sanitized(valid_wav, default_action):
    """Malicious app label is cleaned before reaching the LLM prompt."""
    mock_stt = TranscriptionResult(
        transcript="hello", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=mock_stt),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=default_action),
        ) as mock_action,
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
                data={"app": "Gma<il>!!"},
            )
    assert resp.status_code == 200
    assert mock_action.await_args.kwargs["app"] == "Gmail"


@pytest.mark.asyncio
async def test_process_app_empty_after_cleaning_is_none(valid_wav, default_action):
    mock_stt = TranscriptionResult(
        transcript="hello", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=mock_stt),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=default_action),
        ) as mock_action,
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
                data={"app": "!!!<>"},
            )
    assert resp.status_code == 200
    assert mock_action.await_args.kwargs["app"] is None


@pytest.mark.asyncio
async def test_agent_app_injection_sanitized():
    """Agent endpoint strips markup from app before the LLM call."""
    mock_result = LLMResult(
        text="Hello world.",
        elapsed_ms=10.0,
        prompt_tokens=5,
        completion_tokens=3,
        cached_tokens=0,
        reasoning_tokens=0,
    )
    with patch(
        "app.services.llm_service.complete",
        new=AsyncMock(return_value=mock_result),
    ) as mock_complete:
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/agent",
                json={"content": "hello world", "app": "<b>Gmail!!"},
            )
    assert resp.status_code == 200
    user_text = mock_complete.await_args.args[1]
    assert "<app>bGmail</app>" in user_text
    assert "<b>" not in user_text


def test_stream_app_injection_sanitized():
    """Stream hello-frame app is cleaned before action_service sees it."""
    provider = FakeStreamProvider()
    with (
        patch("app.api.v1.stream.get_stt_provider", return_value=provider),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=make_action_result()),
        ) as mock_action,
    ):
        client = TestClient(app)
        with client.websocket_connect("/v1/stream") as ws:
            ws.send_json(
                {
                    "type": "start",
                    "device_id": "test-device-1",
                    "box_text": "old text",
                    "app": "Gma<il>!!",
                }
            )
            # 12 x 50 ms = 0.6 s, above the 0.3 s minimum duration guardrail.
            for _ in range(12):
                ws.send_bytes(LOUD_CHUNK)
            ws.send_json({"type": "end"})
            while True:
                try:
                    frame = ws.receive_json()
                except Exception:  # noqa: BLE001 -- server closed
                    break
                if frame["type"] in ("final", "error"):
                    assert frame["type"] == "final"
                    break
    assert mock_action.await_args.kwargs["app"] == "Gmail"


# --- item 2: device_id logging ---------------------------------------------


def test_safe_device_label_placeholders():
    assert safe_device_label(None) == "none"
    assert safe_device_label("dev-1_ABC") == "dev-1_ABC"
    assert safe_device_label("bad\nid") == "invalid"
    assert safe_device_label("a" * 65) == "invalid"
    assert safe_device_label(123) == "invalid"


@pytest.mark.asyncio
async def test_process_invalid_device_never_logged_raw(
    valid_wav, default_action, log_messages
):
    """Oversized body + hostile device_id: 413 log uses placeholder."""
    oversized = b"RIFF" + b"\x00" * (settings.MAX_AUDIO_BYTES + 10)
    hostile = "bad\nid\x1b[31m"
    mock_stt = TranscriptionResult(
        transcript="hello", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=mock_stt),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=default_action),
        ),
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", oversized, "audio/wav")},
                data={"device_id": hostile},
            )
    assert resp.status_code == 413
    joined = "\n".join(log_messages)
    assert hostile not in joined
    assert "device=invalid" in joined


@pytest.mark.asyncio
async def test_process_valid_device_still_logged(
    valid_wav, default_action, log_messages
):
    mock_stt = TranscriptionResult(
        transcript="hello", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=mock_stt),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=default_action),
        ),
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
                data={"device_id": "dev-1"},
            )
    assert resp.status_code == 200
    assert "dev-1" in "\n".join(log_messages)


# --- item 3: auth before body ----------------------------------------------


@pytest.mark.asyncio
async def test_process_auth_required_missing_token_is_401_without_pipeline(
    valid_wav, monkeypatch
):
    """401 fires before the upload is read or the pipeline runs."""
    monkeypatch.setattr(settings, "AUTH_REQUIRED", True)
    with patch(
        "app.services.pipeline.run", new=AsyncMock()
    ) as mock_run:
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
            )
    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}
    mock_run.assert_not_awaited()


@pytest.mark.asyncio
async def test_process_auth_not_required_allows_anonymous(
    valid_wav, default_action, monkeypatch
):
    """AUTH_REQUIRED=false behavior is unchanged: no token, 200."""
    monkeypatch.setattr(settings, "AUTH_REQUIRED", False)
    mock_stt = TranscriptionResult(
        transcript="hello", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=mock_stt),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=default_action),
        ),
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
            )
    assert resp.status_code == 200


# --- item 4: overall timeout ------------------------------------------------


@pytest.mark.asyncio
async def test_process_pipeline_timeout_returns_504(valid_wav):
    async def slow(*args, **kwargs):
        await asyncio.sleep(5)
        raise AssertionError("should have been cancelled")

    with (
        patch("app.services.pipeline.run", new=AsyncMock(side_effect=slow)),
        patch("app.api.v1.process.PROCESS_TIMEOUT_S", 0.05),
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
            )
    assert resp.status_code == 504
    assert resp.json() == {"detail": "Speech processing timed out"}


@pytest.mark.asyncio
async def test_process_fast_pipeline_not_timed_out(valid_wav, default_action):
    """A normal-speed pipeline still returns 200 through the timeout wrapper."""
    mock_stt = TranscriptionResult(
        transcript="hello", elapsed_ms=10.0, audio_duration_ms=1000
    )
    with (
        patch(
            "app.services.stt_service.transcribe",
            new=AsyncMock(return_value=mock_stt),
        ),
        patch(
            "app.services.action_service.process",
            new=AsyncMock(return_value=default_action),
        ),
    ):
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://test"
        ) as client:
            resp = await client.post(
                "/v1/process",
                files={"audio": ("audio.wav", valid_wav, "audio/wav")},
            )
    assert resp.status_code == 200


# --- item 5: usage-write failures -------------------------------------------


def test_record_voice_failure_counts_and_logs(monkeypatch, log_messages):
    """Failures never raise, log an error line, and count consecutively."""

    def boom():
        raise RuntimeError("db down")

    monkeypatch.setattr("app.db.session.session_scope", boom)
    assert usage_service.record_voice(1, 10, 2.5, "dev-1") is None
    assert usage_service._consecutive_write_failures == 1
    assert usage_service.record_cleanup(1, 50) is None
    assert usage_service._consecutive_write_failures == 2

    joined = "\n".join(log_messages)
    assert "consecutive_failures=2" in joined
    assert "RuntimeError" in joined
    assert "db down" not in joined  # class name only, never the message


def test_record_success_resets_failure_count(monkeypatch, log_messages):
    """A successful write resets the consecutive-failure count."""
    from app.db import session as session_mod
    from app.db.models import Base, User
    from app.db.session import close_db, init_db

    real_scope = session_mod.session_scope

    def boom():
        raise RuntimeError("db down")

    monkeypatch.setattr(session_mod, "session_scope", boom)
    usage_service.record_voice(1, 10, 2.5, "dev-1")
    assert usage_service._consecutive_write_failures == 1

    monkeypatch.setattr(session_mod, "session_scope", real_scope)
    close_db()
    url = "sqlite:///:memory:"
    monkeypatch.setattr(settings, "DATABASE_URL", url)
    init_db(url)
    Base.metadata.create_all(session_mod._engine)
    try:
        with real_scope() as session:
            session.add(User(public_id="usr_secfix1", plan="free"))
            session.flush()
            uid = (
                session.query(User)
                .filter_by(public_id="usr_secfix1")
                .one()
                .id
            )
        usage_service.record_voice(uid, 10, 2.5, "dev-1")
    finally:
        close_db()
    assert usage_service._consecutive_write_failures == 0
