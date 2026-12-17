"""storage_service tests: fake S3 client, temp SQLite DB, no network.

Covers: consent save, no-consent skip, password skip, upload failure,
DB-failure compensation delete, unconfigured skip, and that exception
text never reaches the logs.
"""

import re
import sys
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from types import ModuleType

import pytest
from loguru import logger

from app.core.config import settings
from app.db.models import Base, User, VoiceSample
from app.db.session import close_db, init_db
from app.services import storage_service

SECRET = "super-secret-exception-text-12345"
AUDIO = b"RIFFfake-wav-bytes"


class FakeStorageClient:
    """In-memory stand-in for a boto3 S3 client."""

    def __init__(self):
        self.objects = {}
        self.puts = []
        self.deleted = []
        self.fail_put = False
        self.fail_delete_keys = set()
        self.fail_bulk_delete = False

    def put_object(self, Bucket, Key, Body, ContentType=None):
        if self.fail_put:
            raise RuntimeError(SECRET)
        self.puts.append((Bucket, Key, Body, ContentType))
        self.objects[Key] = Body
        return {"ETag": "fake"}

    def delete_object(self, Bucket, Key):
        self.deleted.append(Key)
        if Key in self.fail_delete_keys:
            raise RuntimeError(SECRET)
        self.objects.pop(Key, None)
        return {}

    def delete_objects(self, Bucket, Delete):
        if self.fail_bulk_delete:
            raise RuntimeError(SECRET)
        errors = []
        for obj in Delete["Objects"]:
            key = obj["Key"]
            if key in self.fail_delete_keys:
                errors.append({"Key": key, "Code": "AccessDenied", "Message": SECRET})
            else:
                self.deleted.append(key)
                self.objects.pop(key, None)
        return {"Errors": errors}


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
def log_messages():
    messages = []
    handler = logger.add(lambda m: messages.append(str(m)), level="DEBUG",
                         format="{message}")
    yield messages
    logger.remove(handler)


def _user(public_id="usr_save1", consent=True):
    from app.db.session import session_scope

    with session_scope() as session:
        user = User(public_id=public_id, plan="free", training_consent=consent)
        session.add(user)
        session.flush()
        return user.id


def _samples():
    from app.db.session import session_scope

    with session_scope() as session:
        return session.query(VoiceSample).all()


def _save(user_id, **overrides):
    kwargs = {
        "audio_bytes": AUDIO,
        "transcript": "raw words",
        "cleaned_text": "Raw words.",
        "languages": ["English", "Hindi"],
        "app": "Gmail",
        "is_password_field": False,
    }
    kwargs.update(overrides)
    return storage_service.save_voice_sample(user_id, **kwargs)


def test_save_with_consent(db, fake_client):
    """Consent ON: object uploaded under users/{public_id}/{uuid}.wav + row."""
    uid = _user(consent=True)
    assert _save(uid) is None

    assert len(fake_client.puts) == 1
    bucket, key, body, content_type = fake_client.puts[0]
    assert bucket == "test-bucket"
    assert re.fullmatch(r"users/usr_save1/[0-9a-f-]{36}\.wav", key)
    assert body == AUDIO
    assert content_type == "audio/wav"

    rows = _samples()
    assert len(rows) == 1
    row = rows[0]
    assert row.user_id == uid
    assert row.storage_path == key
    assert row.transcript == "raw words"
    assert row.cleaned_text == "Raw words."
    assert row.language == "English,Hindi"
    assert row.app == "Gmail"
    assert row.created_at is not None


def test_no_save_without_consent(db, fake_client):
    """Consent OFF (or missing user): no upload, no row."""
    uid = _user(consent=False)
    _save(uid)
    _save(999999)  # missing user
    assert fake_client.puts == []
    assert _samples() == []


def test_no_save_password_field(db, fake_client):
    """Consent ON but password field: never saved."""
    uid = _user(consent=True)
    _save(uid, is_password_field=True)
    assert fake_client.puts == []
    assert _samples() == []


def test_no_save_empty_transcript(db, fake_client):
    uid = _user(consent=True)
    _save(uid, transcript="   ", cleaned_text=None)
    assert fake_client.puts == []
    assert _samples() == []


def test_upload_failure_does_not_raise(db, fake_client, log_messages):
    """PUT raises: save returns None, no row, secret stays out of logs."""
    uid = _user(consent=True)
    fake_client.fail_put = True
    assert _save(uid) is None
    assert _samples() == []
    joined = "\n".join(log_messages)
    assert SECRET not in joined
    assert "RuntimeError" in joined


def test_db_failure_deletes_uploaded_object(db, fake_client, log_messages,
                                            monkeypatch):
    """Insert fails after PUT: compensating DELETE of the object runs."""
    from app.db import session as session_mod

    uid = _user(consent=True)
    real_scope = session_mod.session_scope
    calls = {"n": 0}

    @contextmanager
    def flaky_scope():
        calls["n"] += 1
        if calls["n"] == 2:  # consent read is 1, insert is 2
            raise RuntimeError(SECRET)
        with real_scope() as session:
            yield session

    monkeypatch.setattr(session_mod, "session_scope", flaky_scope)

    assert _save(uid) is None
    assert len(fake_client.puts) == 1
    key = fake_client.puts[0][1]
    assert fake_client.deleted == [key]
    assert fake_client.objects == {}
    assert SECRET not in "\n".join(log_messages)


def test_unconfigured_storage_skips_quietly(db, monkeypatch, log_messages):
    """Any missing STORAGE_* value: no client built, no raise, no row."""
    uid = _user(consent=True)
    monkeypatch.setattr(storage_service, "_client", None)
    for name in ("STORAGE_ENDPOINT", "STORAGE_BUCKET", "STORAGE_KEY",
                 "STORAGE_SECRET"):
        monkeypatch.setattr(settings, name, None)
    assert _save(uid) is None
    assert _samples() == []


def _add_sample(user_id, path, created_at):
    from app.db.session import session_scope

    with session_scope() as session:
        session.add(
            VoiceSample(
                user_id=user_id,
                storage_path=path,
                transcript="t",
                created_at=created_at,
            )
        )


def test_delete_user_samples(db, fake_client):
    """Delete removes objects+rows for that user only; failures keep rows."""
    uid1 = _user(public_id="usr_del1", consent=True)
    uid2 = _user(public_id="usr_del2", consent=True)
    now = datetime.now(timezone.utc)
    _add_sample(uid1, "users/usr_del1/a.wav", now)
    _add_sample(uid1, "users/usr_del1/b.wav", now)
    _add_sample(uid2, "users/usr_del2/c.wav", now)
    for path in ("users/usr_del1/a.wav", "users/usr_del1/b.wav",
                 "users/usr_del2/c.wav"):
        fake_client.objects[path] = AUDIO
    fake_client.fail_delete_keys = {"users/usr_del1/b.wav"}

    counts = storage_service.delete_user_samples(uid1)
    assert counts == {"deleted_files": 1, "deleted_rows": 1, "failed": 1}
    remaining = {r.storage_path for r in _samples()}
    assert remaining == {"users/usr_del1/b.wav", "users/usr_del2/c.wav"}
    assert "users/usr_del1/a.wav" not in fake_client.objects

    # Idempotent for a user with nothing left (after clearing the failure).
    fake_client.fail_delete_keys = set()
    counts = storage_service.delete_user_samples(uid1)
    assert counts == {"deleted_files": 1, "deleted_rows": 1, "failed": 0}
    counts = storage_service.delete_user_samples(uid1)
    assert counts == {"deleted_files": 0, "deleted_rows": 0, "failed": 0}


def test_purge_expired_samples(db, fake_client):
    """Only rows older than 90 days are purged (objects + rows)."""
    uid = _user(consent=True)
    now = datetime.now(timezone.utc)
    _add_sample(uid, "users/usr_save1/old.wav", now - timedelta(days=91))
    _add_sample(uid, "users/usr_save1/edge.wav", now - timedelta(days=90))
    _add_sample(uid, "users/usr_save1/new.wav", now - timedelta(days=89))
    for path in ("users/usr_save1/old.wav", "users/usr_save1/edge.wav",
                 "users/usr_save1/new.wav"):
        fake_client.objects[path] = AUDIO

    counts = storage_service.purge_expired_samples(now)
    assert counts == {"deleted_files": 1, "deleted_rows": 1, "failed": 0}
    remaining = {r.storage_path for r in _samples()}
    assert remaining == {"users/usr_save1/edge.wav", "users/usr_save1/new.wav"}
    assert "users/usr_save1/old.wav" not in fake_client.objects


def test_purge_unconfigured_counts_failed(db, monkeypatch):
    """Purge with no storage configured: nothing deleted, failures counted."""
    uid = _user(consent=True)
    now = datetime.now(timezone.utc)
    _add_sample(uid, "users/usr_save1/old.wav", now - timedelta(days=91))
    monkeypatch.setattr(storage_service, "_client", None)
    for name in ("STORAGE_ENDPOINT", "STORAGE_BUCKET", "STORAGE_KEY",
                 "STORAGE_SECRET"):
        monkeypatch.setattr(settings, name, None)
    counts = storage_service.purge_expired_samples(now)
    assert counts == {"deleted_files": 0, "deleted_rows": 0, "failed": 1}
    assert len(_samples()) == 1


def test_bulk_delete_failure_falls_back_to_per_key(db, fake_client, log_messages):
    """delete_objects raising (unsupported bulk) falls back per-key.

    Same counts behavior: successes deleted, the one failing key kept.
    """
    uid = _user(consent=True)
    now = datetime.now(timezone.utc)
    _add_sample(uid, "users/usr_save1/a.wav", now)
    _add_sample(uid, "users/usr_save1/b.wav", now)
    for path in ("users/usr_save1/a.wav", "users/usr_save1/b.wav"):
        fake_client.objects[path] = AUDIO
    fake_client.fail_bulk_delete = True
    fake_client.fail_delete_keys = {"users/usr_save1/b.wav"}

    counts = storage_service.delete_user_samples(uid)
    assert counts == {"deleted_files": 1, "deleted_rows": 1, "failed": 1}
    assert {r.storage_path for r in _samples()} == {"users/usr_save1/b.wav"}
    assert "users/usr_save1/a.wav" not in fake_client.objects
    assert SECRET not in "\n".join(log_messages)


def test_client_built_with_path_style_and_s3v4(monkeypatch):
    """_get_client passes s3v4 + path-style Config to boto3 (fake modules)."""
    captured = {}

    class FakeConfig:
        def __init__(self, **kwargs):
            captured["config"] = kwargs

    sentinel = object()

    def fake_client_factory(*args, **kwargs):
        captured["args"] = args
        captured["kwargs"] = kwargs
        return sentinel

    fake_boto3 = ModuleType("boto3")
    fake_boto3.client = fake_client_factory
    fake_botocore = ModuleType("botocore")
    fake_config_mod = ModuleType("botocore.config")
    fake_config_mod.Config = FakeConfig
    fake_botocore.config = fake_config_mod

    monkeypatch.setitem(sys.modules, "boto3", fake_boto3)
    monkeypatch.setitem(sys.modules, "botocore", fake_botocore)
    monkeypatch.setitem(sys.modules, "botocore.config", fake_config_mod)
    monkeypatch.setattr(storage_service, "_client", None)
    monkeypatch.setattr(settings, "STORAGE_ENDPOINT", "https://example.invalid")
    monkeypatch.setattr(settings, "STORAGE_BUCKET", "test-bucket")
    monkeypatch.setattr(settings, "STORAGE_KEY", "test-key")
    monkeypatch.setattr(settings, "STORAGE_SECRET", "test-secret")
    monkeypatch.setattr(settings, "STORAGE_REGION", "eu-central-1")

    assert storage_service._get_client() is sentinel
    assert captured["args"] == ("s3",)
    assert captured["kwargs"]["endpoint_url"] == "https://example.invalid"
    assert captured["kwargs"]["aws_access_key_id"] == "test-key"
    assert captured["kwargs"]["aws_secret_access_key"] == "test-secret"
    assert captured["kwargs"]["region_name"] == "eu-central-1"
    assert captured["config"] == {
        "signature_version": "s3v4",
        "s3": {"addressing_style": "path"},
    }
