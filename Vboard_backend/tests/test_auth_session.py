"""POST /v1/auth/logout tests: seeded DB rows, temp SQLite, no network."""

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


def _token(public_id="usr_sess1"):
    return jwt.encode(
        {
            "sub": public_id,
            "exp": datetime.now(timezone.utc) + timedelta(minutes=60),
        },
        TEST_SECRET,
        algorithm="HS256",
    )


def _seed(public_id="usr_sess1"):
    """User + two live device sessions. Returns user id."""
    from app.db.session import session_scope

    with session_scope() as session:
        session.add(
            User(
                public_id=public_id,
                email="sess@example.com",
                name="Sess User",
                plan="free",
            )
        )
        session.flush()
        user = session.query(User).filter_by(public_id=public_id).one()
        for device, raw in (("pixel-8", "raw-pixel-8"), ("other", "raw-other")):
            session.add(
                RefreshToken(
                    user_id=user.id,
                    device_id=device,
                    token_hash=hash_refresh_token(raw),
                    expires_at=datetime.now(timezone.utc) + timedelta(days=30),
                )
            )
        return user.id


def _live_count(device=None):
    from app.db.session import session_scope

    with session_scope() as session:
        query = session.query(RefreshToken).filter(
            RefreshToken.revoked_at.is_(None)
        )
        if device:
            query = query.filter_by(device_id=device)
        return query.count()


@pytest.mark.asyncio
async def test_logout_revokes_only_this_device(db):
    """204: pixel-8 burned, other-phone session untouched."""
    _seed()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.post(
            "/v1/auth/logout",
            json={"device_id": "pixel-8"},
            headers={"Authorization": f"Bearer {_token()}"},
        )

    assert resp.status_code == 204
    assert resp.content == b""
    assert _live_count("pixel-8") == 0
    assert _live_count("other") == 1


@pytest.mark.asyncio
async def test_logout_unknown_device_still_204(db):
    """Idempotent: unknown device changes nothing, still 204."""
    _seed()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.post(
            "/v1/auth/logout",
            json={"device_id": "never-seen"},
            headers={"Authorization": f"Bearer {_token()}"},
        )

    assert resp.status_code == 204
    assert _live_count() == 2


@pytest.mark.asyncio
async def test_logout_no_token_401(db):
    """No Bearer: 401 in the existing {"detail": ...} style."""
    _seed()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.post("/v1/auth/logout", json={"device_id": "pixel-8"})

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}
    assert _live_count() == 2


@pytest.mark.asyncio
async def test_logout_all_revokes_every_device(db):
    """204: every live token of the user burned, other users untouched."""
    from app.db.session import session_scope

    _seed()
    with session_scope() as session:
        session.add(
            User(
                public_id="usr_other",
                email="other@example.com",
                name="Other",
                plan="free",
            )
        )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.post(
            "/v1/auth/logout-all",
            headers={"Authorization": f"Bearer {_token()}"},
        )

    assert resp.status_code == 204
    assert resp.content == b""
    with session_scope() as session:
        me = session.query(User).filter_by(public_id="usr_sess1").one()
        assert (
            session.query(RefreshToken)
            .filter_by(user_id=me.id)
            .filter(RefreshToken.revoked_at.is_(None))
            .count()
            == 0
        )


@pytest.mark.asyncio
async def test_logout_all_no_token_401(db):
    """No Bearer: 401, nothing revoked."""
    _seed()

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport, base_url="http://test"
    ) as client:
        resp = await client.post("/v1/auth/logout-all")

    assert resp.status_code == 401
    assert resp.json() == {"detail": "Missing bearer token"}
    assert _live_count() == 2
