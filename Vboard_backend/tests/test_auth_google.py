"""POST /v1/auth/google tests: fake Google verifier, temp SQLite, no network."""

import hashlib
from datetime import datetime, timedelta, timezone

import httpx
import jwt
import pytest

from app.core.config import settings
from app.db.models import Base, Device, RefreshToken, User
from app.db.session import close_db, init_db
from app.main import app

TEST_SECRET = "test-only-secret-minimum-32-bytes-long"

FAKE_PAYLOAD = {
    "sub": "google-sub-123",
    "email": "gio@example.com",
    "email_verified": True,
    "name": "Gio Test",
}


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
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    monkeypatch.setattr(settings, "GOOGLE_CLIENT_ID", "test-client-id")
    init_db(url)
    Base.metadata.create_all(session_mod._engine)
    yield url
    close_db()


def _fake_verifier(payload):
    def _verify(token, request, audience):
        assert audience == "test-client-id"
        return dict(payload)

    return _verify


def _bad_verifier(token, request, audience):
    raise ValueError("bad token")


def _today():
    from zoneinfo import ZoneInfo

    return datetime.now(timezone.utc).astimezone(ZoneInfo("Asia/Kolkata")).date()


async def _post(client, body):
    return await client.post("/v1/auth/google", json=body)


@pytest.mark.asyncio
async def test_google_login_new_user(db, monkeypatch):
    """New user: row created, device upserted, hash stored, pair returned."""
    import google.oauth2.id_token

    monkeypatch.setattr(
        google.oauth2.id_token, "verify_oauth2_token", _fake_verifier(FAKE_PAYLOAD)
    )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(
            client,
            {
                "id_token": "fake-google-jwt",
                "device_id": "pixel-8",
                "app_version": "1.2.3",
            },
        )

    assert resp.status_code == 200
    data = resp.json()
    assert data["user"]["id"].startswith("usr_")
    assert data["user"]["email"] == "gio@example.com"
    assert data["expires_in"] == settings.JWT_ACCESS_MINUTES * 60
    assert data["access_token"] and data["refresh_token"]
    assert data["refresh_token"] != "fake-google-jwt"  # raw value, never logged

    from app.db.session import session_scope

    with session_scope() as session:
        user = session.query(User).filter_by(google_sub="google-sub-123").one()
        assert user.public_id == data["user"]["id"]
        dev = session.query(Device).filter_by(device_id="pixel-8").one()
        assert dev.user_id == user.id
        assert dev.app_version == "1.2.3"
        row = session.query(RefreshToken).filter_by(user_id=user.id).one()
        assert row.token_hash == hashlib.sha256(
            data["refresh_token"].encode()
        ).hexdigest()
        assert row.token_hash != data["refresh_token"]
        assert row.revoked_at is None


@pytest.mark.asyncio
async def test_google_login_existing_user(db, monkeypatch):
    """Returning user: same public id, name refreshed, no duplicate row."""
    import google.oauth2.id_token

    from app.db.session import session_scope

    monkeypatch.setattr(
        google.oauth2.id_token, "verify_oauth2_token", _fake_verifier(FAKE_PAYLOAD)
    )
    with session_scope() as session:
        session.add(
            User(
                public_id="usr_existing",
                google_sub="google-sub-123",
                email="old@example.com",
                name="Old Name",
                plan="premium",
            )
        )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(client, {"id_token": "x", "device_id": "pixel-8"})

    assert resp.status_code == 200
    data = resp.json()
    assert data["user"]["id"] == "usr_existing"
    assert data["user"]["name"] == "Gio Test"  # refreshed from Google
    assert data["user"]["email"] == "gio@example.com"
    with session_scope() as session:
        assert session.query(User).count() == 1


@pytest.mark.asyncio
async def test_google_login_unverified_email_401(db, monkeypatch):
    """email_verified=false is rejected in the existing {"detail": ...} style."""
    import google.oauth2.id_token

    payload = dict(FAKE_PAYLOAD, email_verified=False)
    monkeypatch.setattr(
        google.oauth2.id_token, "verify_oauth2_token", _fake_verifier(payload)
    )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(client, {"id_token": "x"})

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Google email is not verified"}


@pytest.mark.asyncio
async def test_google_login_bad_token_401(db, monkeypatch):
    """Signature/audience/expiry failures map to 401, never leak details."""
    import google.oauth2.id_token

    monkeypatch.setattr(
        google.oauth2.id_token, "verify_oauth2_token", _bad_verifier
    )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(client, {"id_token": "bogus"})

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Invalid Google token"}


@pytest.mark.asyncio
async def test_google_login_unconfigured_501(db, monkeypatch):
    """Missing GOOGLE_CLIENT_ID fails closed before any verification."""
    monkeypatch.setattr(settings, "GOOGLE_CLIENT_ID", None)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(client, {"id_token": "x"})

    assert resp.status_code == 501
    assert resp.json() == {"detail": "Google login is not configured"}


@pytest.mark.asyncio
async def test_relogin_after_delete_carries_usage(db, monkeypatch):
    """Deleted user signing in again reactivates on the SAME row; counts kept."""
    import google.oauth2.id_token

    from app.db.models import UsageDaily as _Usage
    from app.db.models import User as _User
    from app.db.session import session_scope

    monkeypatch.setattr(
        google.oauth2.id_token, "verify_oauth2_token", _fake_verifier(FAKE_PAYLOAD)
    )
    with session_scope() as session:
        session.add(
            User(
                public_id="usr_relogin",
                google_sub="google-sub-123",
                email="gio@example.com",
                name="Gio",
                plan="free",
            )
        )
        session.flush()
        user = session.query(_User).filter_by(public_id="usr_relogin").one()
        session.add(_Usage(user_id=user.id, day=_today(), words=100, cleanups=2))

    access = jwt.encode(
        {
            "sub": "usr_relogin",
            "exp": datetime.now(timezone.utc) + timedelta(minutes=60),
        },
        TEST_SECRET,
        algorithm="HS256",
    )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        gone = await client.delete(
            "/v1/me", headers={"Authorization": f"Bearer {access}"}
        )
        assert gone.status_code == 204
        # Same Google account signs in again: reactivated, not rejected.
        back = await _post(client, {"id_token": "x", "device_id": "pixel-8"})
        assert back.status_code == 200
        assert back.json()["user"]["id"] == "usr_relogin"
        # Weekly counts carried over, not reset.
        me = await client.get(
            "/v1/me",
            headers={"Authorization": f"Bearer {back.json()['access_token']}"},
        )
        assert me.status_code == 200
        assert me.json()["voice"]["words_used"] == 100
        assert me.json()["cleanup"]["used"] == 2
        assert me.json()["streak_days"] >= 1
