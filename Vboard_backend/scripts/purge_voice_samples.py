"""Daily retention purge for opt-in voice samples (90-day retention).

Deletes sample objects + rows older than the retention window via
app.services.storage_service.purge_expired_samples. Prints counts only —
never transcripts, keys, endpoints, or secrets.

Run daily from Vboard_backend (external cron/systemd), e.g.:
    python -m scripts.purge_voice_samples
Exits non-zero when DATABASE_URL or any STORAGE_* setting is missing.
"""

from __future__ import annotations

import sys
from datetime import datetime, timezone

from app.core.config import settings
from app.services import storage_service

_STORAGE_REQUIRED = (
    "STORAGE_ENDPOINT",
    "STORAGE_BUCKET",
    "STORAGE_KEY",
    "STORAGE_SECRET",
)


def main(argv: list[str] | None = None) -> int:
    if not settings.DATABASE_URL:
        raise SystemExit("DATABASE_URL is not set — check the backend .env")
    missing = [
        name for name in _STORAGE_REQUIRED if not getattr(settings, name)
    ]
    if missing:
        # Setting names only — never values.
        raise SystemExit(
            "Missing storage configuration: " + ", ".join(missing)
        )

    from app.db.session import close_db, init_db

    init_db(settings.DATABASE_URL)
    try:
        counts = storage_service.purge_expired_samples(
            datetime.now(timezone.utc)
        )
    finally:
        close_db()

    print(f"deleted_files: {counts['deleted_files']}")
    print(f"deleted_rows: {counts['deleted_rows']}")
    print(f"failed: {counts['failed']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
