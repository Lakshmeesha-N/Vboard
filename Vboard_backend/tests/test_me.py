"""GET /v1/me tests: temp SQLite DB, signed test JWTs, no network."""

from datetime import datetime, timedelta, timezone

import httpx
import jwt
import pytest
from sqlalchemy import create_engine

from app.core.config import settings
from app.db.models import CONSENT_POLICY_VERSION, Base, UsageDaily, User, VoiceSample
from app.db.session import close_db, init_db
from app.main import app
from app.services import storage_service
from tests.test_storage_service import FakeStorageClient

TEST_SECRET = "test-only-secret-minimum-32-bytes-long"


@pytest.fixture
def anyio_backend():
    return "asyncio"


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


def _token(public_id: str, minutes: int = 60) -> str:
    return jwt.encode(
        {
            "sub": public_id,
            "exp": datetime.now(timezone.utc) + timedelta(minutes=minutes),
        },
        TEST_SECRET,
        algorithm="HS256",
    )


def _add_user(
    public_id: str = "usr_test1", plan: str = "free", email: str = "test@example.com"
):
    from app.db.session import session_scope

    with session_scope() as session:
        session.add(
            User(
                public_id=public_id,
                email=email,
                name="Test User",
                plan=plan,
            )
        )


def _add_usage(public_id: str, day_offset: int, words: int, cleanups: int = 0):
    """Add a usage row `day_offset` days before today (India time)."""
    from datetime import date as _date

    from app.db.session import session_scope
    from app.services.usage_service import IST

    from app.db.models import User as _User

    today = datetime.now(timezone.utc).astimezone(IST).date()
    day = _date.fromordinal(today.toordinal() + day_offset)
    with session_scope() as session:
        user = session.query(_User).filter_by(public_id=public_id).one()
        session.add(
            UsageDaily(
                user_id=user.id, day=day, words=words, cleanups=cleanups
            )
        )


async def _get(client, token=None):
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    return await client.get("/v1/me", headers=headers)


@pytest.mark.asyncio
async def test_me_success_free(db, monkeypatch):
    """Happy path: public id only, weekly sums, IST reset, streak."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    _add_usage("usr_test1", 0, words=120, cleanups=3)
    _add_usage("usr_test1", -1, words=50)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client, _token("usr_test1"))

    assert resp.status_code == 200
    data = resp.json()
    assert data["user"] == {
        "id": "usr_test1",
        "email": "test@example.com",
        "name": "Test User",
        "training_consent": False,
        "consent_updated_at": None,
        "data_delete_requested_at": None,
    }
    assert isinstance(data["user"]["id"], str)
    assert data["plan"] == "free"
    assert data["voice"]["words_used"] == 170
    assert data["voice"]["words_limit"] == 2000
    assert data["voice"]["resets_at"].endswith("+05:30")
    assert data["cleanup"] == {"used": 3, "limit": 500}
    assert data["streak_days"] == 2
    assert "audio" not in resp.text  # hidden audio-seconds cap never exposed


@pytest.mark.asyncio
async def test_me_no_token_401(db, monkeypatch):
    """Missing Bearer fails in the existing {"detail": ...} style."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client)

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}


@pytest.mark.asyncio
async def test_me_expired_token_401(db, monkeypatch):
    """Expired JWT is rejected without touching the DB user."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client, _token("usr_test1", minutes=-5))

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Token has expired"}


@pytest.mark.asyncio
async def test_me_streak_ends_yesterday(db, monkeypatch):
    """No usage today: streak counts back from yesterday; a gap breaks it."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    _add_usage("usr_test1", -1, words=10)
    _add_usage("usr_test1", -2, words=10)
    _add_usage("usr_test1", -4, words=10)  # gap on -3

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client, _token("usr_test1"))

    assert resp.status_code == 200
    assert resp.json()["streak_days"] == 2


@pytest.mark.asyncio
async def test_me_premium_limits(db, monkeypatch):
    """Plan comes from the DB row; premium limits apply."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user(public_id="usr_prem", plan="premium")

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client, _token("usr_prem"))

    assert resp.status_code == 200
    data = resp.json()
    assert data["plan"] == "premium"
    assert data["voice"]["words_limit"] == 20000
    assert data["cleanup"]["limit"] == 5000
    assert data["streak_days"] == 0


@pytest.mark.asyncio
async def test_process_auth_gate_on_without_token_401(monkeypatch):
    """With AUTH_REQUIRED=true, /v1/process without Bearer is 401."""
    from tests.test_audio import create_in_memory_wav

    monkeypatch.setattr(settings, "AUTH_REQUIRED", True)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        wav = create_in_memory_wav(sample_rate=16000, duration_s=1.0)
        resp = await client.post(
            "/v1/process", files={"audio": ("audio.wav", wav, "audio/wav")}
        )

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}


@pytest.mark.asyncio
async def test_patch_me_name(db, monkeypatch):
    """PATCH updates only the name; email/plan/usage untouched."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    _add_usage("usr_test1", 0, words=40)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.patch(
            "/v1/me",
            json={"name": "  New Name  "},
            headers={"Authorization": f"Bearer {_token('usr_test1')}"},
        )

    assert resp.status_code == 200
    data = resp.json()
    assert data["user"]["name"] == "New Name"  # trimmed
    assert data["user"]["email"] == "test@example.com"
    assert data["user"]["id"] == "usr_test1"
    assert data["plan"] == "free"
    assert data["voice"]["words_used"] == 40


@pytest.mark.asyncio
async def test_patch_me_blank_name_400(db, monkeypatch):
    """Blank or over-long names are rejected in {"detail": ...} style."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        for bad in ("   ", "", "x" * 256):
            resp = await client.patch(
                "/v1/me",
                json={"name": bad},
                headers={"Authorization": f"Bearer {_token('usr_test1')}"},
            )
            assert resp.status_code == 400
            assert resp.json() == {"detail": "Invalid name"}


@pytest.mark.asyncio
async def test_patch_me_no_token_401(db, monkeypatch):
    """No Bearer: 401, name unchanged."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.patch("/v1/me", json={"name": "Hacker"})

    assert resp.status_code == 401

    from app.db.session import session_scope

    with session_scope() as session:
        from app.db.models import User as _User

        assert session.query(_User).first().name == "Test User"


@pytest.mark.asyncio
async def test_delete_me_wipes_account(db, monkeypatch):
    """204: soft-deleted, tokens revoked, devices gone, usage rows KEPT."""
    from app.db.models import Device as _Device
    from app.db.models import RefreshToken as _Refresh
    from app.db.models import UsageDaily as _Usage
    from app.db.models import User as _User
    from app.services.auth_service import hash_refresh_token

    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    _add_usage("usr_test1", 0, words=40, cleanups=1)

    from app.db.session import session_scope

    with session_scope() as session:
        user = session.query(_User).filter_by(public_id="usr_test1").one()
        session.add(
            _Device(user_id=user.id, device_id="pixel-8", last_seen=None)
        )
        session.add(
            _Refresh(
                user_id=user.id,
                device_id="pixel-8",
                token_hash=hash_refresh_token("live-raw"),
                expires_at=datetime.now(timezone.utc) + timedelta(days=30),
            )
        )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete(
            "/v1/me", headers={"Authorization": f"Bearer {_token('usr_test1')}"}
        )
        assert resp.status_code == 204
        assert resp.content == b""
        # Token from the deleted account no longer resolves.
        resp2 = await client.get(
            "/v1/me", headers={"Authorization": f"Bearer {_token('usr_test1')}"}
        )
        assert resp2.status_code == 401

    with session_scope() as session:
        user = session.query(_User).filter_by(public_id="usr_test1").one()
        assert user.deleted_at is not None
        # Usage rows are kept (counts only) so a re-login carries counts over.
        row = session.query(_Usage).filter_by(user_id=user.id).one()
        assert (row.words, row.cleanups) == (40, 1)
        assert session.query(_Device).filter_by(user_id=user.id).count() == 0
        assert (
            session.query(_Refresh)
            .filter_by(user_id=user.id)
            .filter(_Refresh.revoked_at.is_(None))
            .count()
            == 0
        )


@pytest.mark.asyncio
async def test_delete_me_no_token_401(db, monkeypatch):
    """No Bearer: 401, account untouched."""
    from app.db.models import User as _User

    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me")

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}

    from app.db.session import session_scope

    with session_scope() as session:
        assert session.query(_User).first().deleted_at is None


# --- PATCH /v1/me/consent ---------------------------------------------------


def _consent_row(public_id):
    from app.db.session import session_scope

    with session_scope() as session:
        return session.query(User).filter_by(public_id=public_id).one()


@pytest.mark.asyncio
async def test_me_consent_defaults_false_in_get(db, monkeypatch):
    """Fresh user: GET /v1/me shows training_consent=false, ts=null."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client, _token("usr_test1"))

    assert resp.status_code == 200
    assert resp.json()["user"]["training_consent"] is False
    assert resp.json()["user"]["consent_updated_at"] is None


@pytest.mark.asyncio
async def test_patch_consent_round_trip_and_metadata(db, monkeypatch):
    """PATCH on -> GET shows true + ts; PATCH off -> false; DB stamped."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    headers = {"Authorization": f"Bearer {_token('usr_test1')}"}

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.patch(
            "/v1/me/consent", json={"training_consent": True}, headers=headers
        )
        assert resp.status_code == 200
        assert resp.json() == {"training_consent": True}

        resp = await _get(client, _token("usr_test1"))
        user = resp.json()["user"]
        assert user["training_consent"] is True
        assert user["consent_updated_at"] is not None
        parsed = datetime.fromisoformat(user["consent_updated_at"])
        assert parsed.tzinfo is not None

        row = _consent_row("usr_test1")
        assert row.training_consent is True
        assert row.consent_updated_at is not None
        assert row.consent_policy_version == CONSENT_POLICY_VERSION

        resp = await client.patch(
            "/v1/me/consent", json={"training_consent": False}, headers=headers
        )
        assert resp.status_code == 200
        assert resp.json() == {"training_consent": False}

        resp = await _get(client, _token("usr_test1"))
        assert resp.json()["user"]["training_consent"] is False
        assert resp.json()["user"]["consent_updated_at"] is not None
        assert _consent_row("usr_test1").training_consent is False


@pytest.mark.asyncio
async def test_patch_consent_no_token_401(db, monkeypatch):
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.patch(
            "/v1/me/consent", json={"training_consent": True}
        )

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}
    assert _consent_row("usr_test1").training_consent is False


@pytest.mark.asyncio
async def test_patch_consent_non_bool_422(db, monkeypatch):
    """Strict bool: strings/ints/null/missing are 422 and change nothing."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    headers = {"Authorization": f"Bearer {_token('usr_test1')}"}

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        for bad in ("yes", "true", 1, 0, None):
            resp = await client.patch(
                "/v1/me/consent",
                json={"training_consent": bad},
                headers=headers,
            )
            assert resp.status_code == 422, bad
        resp = await client.patch("/v1/me/consent", json={}, headers=headers)
        assert resp.status_code == 422

    row = _consent_row("usr_test1")
    assert row.training_consent is False
    assert row.consent_updated_at is None
    assert row.consent_policy_version is None


@pytest.mark.asyncio
async def test_patch_consent_db_unset_501(db, monkeypatch):
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    monkeypatch.setattr(settings, "DATABASE_URL", None)
    _add_user()
    headers = {"Authorization": f"Bearer {_token('usr_test1')}"}

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.patch(
            "/v1/me/consent", json={"training_consent": True}, headers=headers
        )

    assert resp.status_code == 501


@pytest.mark.asyncio
async def test_get_me_shape_unchanged_apart_from_consent_fields(db, monkeypatch):
    """Old response shape intact; user object only gains the 2 fields."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user()
    _add_usage("usr_test1", 0, words=40, cleanups=1)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _get(client, _token("usr_test1"))

    assert resp.status_code == 200
    data = resp.json()
    assert set(data.keys()) == {"user", "plan", "voice", "cleanup", "streak_days"}
    assert set(data["user"].keys()) == {
        "id",
        "email",
        "name",
        "training_consent",
        "consent_updated_at",
        "data_delete_requested_at",
    }
    assert set(data["voice"].keys()) == {"words_used", "words_limit", "resets_at"}
    assert set(data["cleanup"].keys()) == {"used", "limit"}
    # Pre-existing values unchanged:
    assert data["user"]["id"] == "usr_test1"
    assert data["user"]["email"] == "test@example.com"
    assert data["user"]["name"] == "Test User"
    assert data["plan"] == "free"
    assert data["voice"]["words_used"] == 40
    assert data["voice"]["words_limit"] == 2000
    assert data["voice"]["resets_at"].endswith("+05:30")
    assert data["cleanup"] == {"used": 1, "limit": 500}
    assert data["streak_days"] == 1


@pytest.mark.asyncio
async def test_patch_consent_other_user_unaffected(db, monkeypatch):
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    _add_user("usr_other", plan="premium", email="other@example.com")
    headers = {"Authorization": f"Bearer {_token('usr_test1')}"}

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.patch(
            "/v1/me/consent", json={"training_consent": True}, headers=headers
        )
        assert resp.status_code == 200
        resp = await _get(client, _token("usr_other"))

    assert resp.json()["user"]["training_consent"] is False
    assert resp.json()["user"]["consent_updated_at"] is None
    other = _consent_row("usr_other")
    assert other.training_consent is False
    assert other.consent_policy_version is None


# --- DELETE /v1/me/data -----------------------------------------------------


@pytest.fixture
def fake_storage(monkeypatch):
    fake = FakeStorageClient()
    monkeypatch.setattr(storage_service, "_client", fake)
    monkeypatch.setattr(settings, "STORAGE_BUCKET", "test-bucket")
    monkeypatch.setattr(settings, "STORAGE_ENDPOINT", "https://example.invalid")
    monkeypatch.setattr(settings, "STORAGE_KEY", "test-key")
    monkeypatch.setattr(settings, "STORAGE_SECRET", "test-secret")
    return fake


def _add_sample(public_id, path, fake):
    from app.db.session import session_scope

    user_id = _consent_row(public_id).id
    with session_scope() as session:
        session.add(
            VoiceSample(user_id=user_id, storage_path=path, transcript="t")
        )
    fake.objects[path] = b"audio"


def _sample_paths(public_id):
    from app.db.session import session_scope

    user_id = _consent_row(public_id).id
    with session_scope() as session:
        return {
            r.storage_path
            for r in session.query(VoiceSample).filter_by(user_id=user_id).all()
        }


def _headers(public_id="usr_test1"):
    return {"Authorization": f"Bearer {_token(public_id)}"}


@pytest.mark.asyncio
async def test_delete_me_data_marks_request_only_caller_and_turns_consent_off(
    db, monkeypatch, fake_storage
):
    """Mark-only: consent off + requested_at stamped; files/rows stay."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    _add_user("usr_other", email="other@example.com")
    from app.db.session import session_scope

    with session_scope() as session:
        user = session.query(User).filter_by(public_id="usr_test1").one()
        user.training_consent = True
    _add_sample("usr_test1", "users/usr_test1/a.wav", fake_storage)
    _add_sample("usr_test1", "users/usr_test1/b.wav", fake_storage)
    _add_sample("usr_other", "users/usr_other/c.wav", fake_storage)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me/data", headers=_headers())

    assert resp.status_code == 200
    body = resp.json()
    assert body["deleted_files"] == 0
    assert body["deleted_rows"] == 0
    assert body["failed"] == 0
    assert body["deletion_requested"] is True
    assert body["requested_at"] is not None
    # Nothing actually deleted yet — team handles deletion later.
    assert _sample_paths("usr_test1") == {
        "users/usr_test1/a.wav",
        "users/usr_test1/b.wav",
    }
    assert _sample_paths("usr_other") == {"users/usr_other/c.wav"}
    assert "users/usr_test1/a.wav" in fake_storage.objects
    assert fake_storage.deleted == []
    row = _consent_row("usr_test1")
    assert row.training_consent is False
    assert row.consent_updated_at is not None
    assert row.data_delete_requested_at is not None
    other = _consent_row("usr_other")
    assert other.data_delete_requested_at is None


@pytest.mark.asyncio
async def test_delete_me_data_idempotent_keeps_first_requested_at(
    db, monkeypatch, fake_storage
):
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    _add_sample("usr_test1", "users/usr_test1/a.wav", fake_storage)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me/data", headers=_headers())
        assert resp.status_code == 200
        first = resp.json()["requested_at"]
        assert first is not None

        resp = await client.delete("/v1/me/data", headers=_headers())
        assert resp.status_code == 200
        body = resp.json()
        assert body["deleted_files"] == 0
        assert body["deleted_rows"] == 0
        assert body["failed"] == 0
        assert body["deletion_requested"] is True
        assert body["requested_at"] == first

    assert _sample_paths("usr_test1") == {"users/usr_test1/a.wav"}
    assert fake_storage.deleted == []


@pytest.mark.asyncio
async def test_delete_me_data_no_token_401(db, monkeypatch, fake_storage):
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    _add_sample("usr_test1", "users/usr_test1/a.wav", fake_storage)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me/data")

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}
    assert _sample_paths("usr_test1") == {"users/usr_test1/a.wav"}
    assert _consent_row("usr_test1").data_delete_requested_at is None


@pytest.mark.asyncio
async def test_delete_me_data_db_unset_501(db, monkeypatch, fake_storage):
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    monkeypatch.setattr(settings, "DATABASE_URL", None)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me/data", headers=_headers())

    assert resp.status_code == 501


@pytest.mark.asyncio
async def test_delete_me_also_purges_samples(db, monkeypatch, fake_storage):
    """DELETE /v1/me still 204 and soft-deletes, and samples are purged."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    _add_sample("usr_test1", "users/usr_test1/a.wav", fake_storage)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me", headers=_headers())

    assert resp.status_code == 204
    assert resp.content == b""
    assert _sample_paths("usr_test1") == set()
    assert fake_storage.objects == {}
    assert _consent_row("usr_test1").deleted_at is not None


@pytest.mark.asyncio
async def test_delete_me_succeeds_when_sample_purge_fails(
    db, monkeypatch, fake_storage
):
    """Purge raising must never block/fail account deletion."""
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    _add_user("usr_test1")
    _add_sample("usr_test1", "users/usr_test1/a.wav", fake_storage)

    def boom(user_id):
        raise RuntimeError("purge-secret-value")

    monkeypatch.setattr(storage_service, "delete_user_samples", boom)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.delete("/v1/me", headers=_headers())

    assert resp.status_code == 204
    assert resp.content == b""
    assert "purge-secret-value" not in resp.text
    assert _consent_row("usr_test1").deleted_at is not None
