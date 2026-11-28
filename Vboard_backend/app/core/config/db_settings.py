from typing import Optional

from pydantic import Field
from pydantic_settings import BaseSettings


class DbSettings(BaseSettings):
    """Postgres + accounts/limits switches (Step 1 foundation, no enforcement)."""

    DATABASE_URL: Optional[str] = Field(
        default=None,
        description="Postgres DSN, e.g. postgresql+psycopg://user:pass@localhost:5432/vboard",
    )
    AUTH_REQUIRED: bool = Field(
        default=False,
        description=(
            "When false, all DB/limit checks are skipped (current APK keeps working)"
        ),
    )

    # Voice quotas (server-owned, never from the phone)
    FREE_WEEKLY_WORDS: int = 2000
    PREMIUM_WEEKLY_WORDS: int = 20000
    # Hidden weekly audio cap; assumption until you set the value (see summary)
    FREE_WEEKLY_AUDIO_S: float = 1800.0
    PREMIUM_WEEKLY_AUDIO_S: float = 18000.0
    MAX_CLIP_S: float = 60.0
    REQ_PER_MIN: int = 10

    # Cleanup (/v1/agent) quota, tracked from content/box chars, separate from voice
    FREE_WEEKLY_CLEANUPS: int = 500
    PREMIUM_WEEKLY_CLEANUPS: int = 5000
    FREE_WEEKLY_CLEANUP_CHARS: int = 50000
    PREMIUM_WEEKLY_CLEANUP_CHARS: int = 500000
