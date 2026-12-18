"""Accounts + usage tables. Counts only — never audio, transcripts, or plain tokens.

Opt-in exception: `voice_samples` stores a transcript/cleaned-text pair plus
an object-storage path, but ONLY for users whose `training_consent` is true
(default false). Audio bytes themselves never live in Postgres.
"""

from __future__ import annotations

import secrets
from datetime import date, datetime, timezone

from sqlalchemy import (
    Boolean,
    Date,
    DateTime,
    Float,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


def generate_public_id() -> str:
    """Opaque public id (JWT sub / API). Never expose the integer PK."""
    return f"usr_{secrets.token_hex(8)}"


def _utcnow() -> datetime:
    return datetime.now(timezone.utc)


class Base(DeclarativeBase):
    pass


# Version of the opt-in voice-sample consent policy. Stamped onto
# users.consent_policy_version whenever consent is set via PATCH /v1/me/consent.
CONSENT_POLICY_VERSION = "1"


class User(Base):
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    # Opaque public id for JWT sub + APIs. Integer `id` stays internal only.
    public_id: Mapped[str] = mapped_column(
        String(32), unique=True, nullable=False, default=generate_public_id
    )
    email: Mapped[str | None] = mapped_column(String(320), unique=True, nullable=True)
    google_sub: Mapped[str | None] = mapped_column(
        String(255), unique=True, nullable=True
    )
    name: Mapped[str | None] = mapped_column(String(255), nullable=True)
    plan: Mapped[str] = mapped_column(String(32), nullable=False, default="free")
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow
    )
    deleted_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True, default=None
    )
    # Opt-in voice-sample saving. Default off; nothing is saved while false.
    training_consent: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=False
    )
    consent_updated_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True, default=None
    )
    consent_policy_version: Mapped[str | None] = mapped_column(
        String(32), nullable=True, default=None
    )
    # Set by DELETE /v1/me/data. Actual file/row deletion is handled later
    # by the team from this timestamp; consent=false stops new saves meanwhile.
    data_delete_requested_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True, default=None
    )


class Device(Base):
    __tablename__ = "devices"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int | None] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=True
    )
    # Raw device string from the phone (matches validators regex, max 64 chars)
    device_id: Mapped[str] = mapped_column(String(64), nullable=False)
    app_version: Mapped[str | None] = mapped_column(String(32), nullable=True)
    last_seen: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True, default=None
    )

    __table_args__ = (
        Index("ix_devices_device_id", "device_id"),
        Index("ix_devices_user_id", "user_id"),
    )


class RefreshToken(Base):
    __tablename__ = "refresh_tokens"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    # Phone device string (not FK to devices.id, so one phone can re-install)
    device_id: Mapped[str | None] = mapped_column(String(64), nullable=True)
    token_hash: Mapped[str] = mapped_column(String(255), unique=True, nullable=False)
    expires_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False
    )
    revoked_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True, default=None
    )


class EmailCode(Base):
    __tablename__ = "email_codes"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    email: Mapped[str] = mapped_column(String(320), nullable=False)
    code_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    expires_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False
    )
    attempts: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    used_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True, default=None
    )

    __table_args__ = (Index("ix_email_codes_email", "email"),)


class UsageDaily(Base):
    """Per-user per-day counters. Numbers only — no text/audio stored here.

    The opt-in exception lives in `VoiceSample` below (consenting users only).
    """

    __tablename__ = "usage_daily"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    day: Mapped[date] = mapped_column(Date, nullable=False)
    words: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    audio_seconds: Mapped[float] = mapped_column(Float, nullable=False, default=0.0)
    cleanups: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    cleanup_chars: Mapped[int] = mapped_column(Integer, nullable=False, default=0)

    __table_args__ = (
        UniqueConstraint("user_id", "day", name="uq_usage_daily_user_day"),
        Index("ix_usage_daily_user_day", "user_id", "day"),
    )


class VoiceSample(Base):
    """One opt-in saved voice sample (consenting users only, default off).

    Postgres holds metadata + the transcript/cleaned-text pair only; the
    audio bytes live in S3-compatible object storage at `storage_path`.
    Rows are created only when the user's `training_consent` is true at
    save time, and are purged after the retention window / on data deletion.
    """

    __tablename__ = "voice_samples"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    # Bucket-relative object key for the audio file (never a URL)
    storage_path: Mapped[str] = mapped_column(
        String(512), unique=True, nullable=False
    )
    transcript: Mapped[str] = mapped_column(Text, nullable=False)
    cleaned_text: Mapped[str | None] = mapped_column(Text, nullable=True)
    language: Mapped[str | None] = mapped_column(String(64), nullable=True)
    app: Mapped[str | None] = mapped_column(String(64), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow
    )

    __table_args__ = (
        Index("ix_voice_samples_user_id", "user_id"),
        Index("ix_voice_samples_created_at", "created_at"),
    )
