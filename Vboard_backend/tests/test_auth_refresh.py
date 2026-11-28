"""POST /v1/auth/refresh tests: seeded DB rows, temp SQLite, no network."""

from datetime import datetime, timedelta, timezone

import httpx
import jwt
import pytest

from app.core.config import settings
from app.db.models import Base, RefreshToken, User
from app.db.session import close_db, init_db
from app.main import app
from app.services.auth_service import hash_refresh_token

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
    monkeypatch.setattr(settings, "JWT_SECRET", TEST_SECRET)
    init_db(url)
    Base.metadata.create_all(session_mod._engine)
    yield url
    close_db()


def _seed_user(public_id="usr_refresh1", raw="raw-refresh-token-1", days=30):
    """Create a user + one live refresh row. Returns (user_id, raw)."""
    from app.db.session import session_scope

    with session_scope() as session:
        session.add(
            User(
                public_id=public_id,
                email="ref@example.com",
                name="Ref User",
                plan="free",
            )
        )
        session.flush()
        user = session.query(User).filter_by(public_id=public_id).one()
        session.add(
            RefreshToken(
                user_id=user.id,
                device_id="pixel-8",
                token_hash=hash_refresh_token(raw),
                expires_at=datetime.now(timezone.utc) + timedelta(days=days),
            )
        )
        return user.id, raw


async def _post(client, body):
    return await client.post("/v1/auth/refresh", json=body)


@pytest.mark.asyncio
async def test_refresh_success_rotates(db):
    """Valid token: new pair issued, old row revoked, hash stored."""
    _seed_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(
            client, {"refresh_token": "raw-refresh-token-1", "device_id": "pixel-8"}
        )

    assert resp.status_code == 200
    data = resp.json()
    assert data["user"]["id"] == "usr_refresh1"
    assert data["access_token"] and data["refresh_token"] != "raw-refresh-token-1"
    decoded = jwt.decode(
        data["access_token"], TEST_SECRET, algorithms=["HS256"]
    )
    assert decoded["sub"] == "usr_refresh1"

    from app.db.session import session_scope

    with session_scope() as session:
        rows = session.query(RefreshToken).all()
        assert len(rows) == 2
        old = session.query(RefreshToken).filter_by(
            token_hash=hash_refresh_token("raw-refresh-token-1")
        ).one()
        assert old.revoked_at is not None
        new = session.query(RefreshToken).filter_by(
            token_hash=hash_refresh_token(data["refresh_token"])
        ).one()
        assert new.revoked_at is None
        assert new.user_id == old.user_id


@pytest.mark.asyncio
async def test_refresh_reuse_burns_session(db):
    """Reusing a revoked token revokes the device's whole session."""
    from app.db.session import session_scope

    _seed_user()
    with session_scope() as session:
        user = session.query(User).filter_by(public_id="usr_refresh1").one()
        session.add(
            RefreshToken(
                user_id=user.id,
                device_id="pixel-8",
                token_hash=hash_refresh_token("second-live-token"),
                expires_at=datetime.now(timezone.utc) + timedelta(days=30),
            )
        )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        first = await _post(
            client, {"refresh_token": "raw-refresh-token-1", "device_id": "pixel-8"}
        )
        assert first.status_code == 200
        # Attacker replays the now-revoked first token.
        replay = await _post(
            client, {"refresh_token": "raw-refresh-token-1", "device_id": "pixel-8"}
        )

    assert replay.status_code == 401
    assert replay.json() == {"detail": "Session revoked, please log in again"}
    with session_scope() as session:
        live = (
            session.query(RefreshToken)
            .filter_by(device_id="pixel-8")
            .filter(RefreshToken.revoked_at.is_(None))
            .count()
        )
        assert live == 0  # whole device session burned


@pytest.mark.asyncio
async def test_refresh_unknown_token_401(db):
    """Unknown token: 401 in the existing {"detail": ...} style."""
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(client, {"refresh_token": "nope", "device_id": "pixel-8"})

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Invalid refresh token"}


@pytest.mark.asyncio
async def test_refresh_expired_401(db):
    """Expired token is rejected without touching other rows."""
    from app.db.session import session_scope

    _seed_user(raw="expired-token", days=-1)

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(
            client, {"refresh_token": "expired-token", "device_id": "pixel-8"}
        )

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Refresh token has expired"}
    with session_scope() as session:
        row = session.query(RefreshToken).filter_by(
            token_hash=hash_refresh_token("expired-token")
        ).one()
        assert row.revoked_at is None  # expiry alone does not burn anything


@pytest.mark.asyncio
async def test_refresh_device_mismatch_401(db):
    """Token bound to another device is rejected."""
    _seed_user()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await _post(
            client, {"refresh_token": "raw-refresh-token-1", "device_id": "other-phone"}
        )

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Invalid refresh token"}
