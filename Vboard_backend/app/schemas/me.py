from typing import Optional

from pydantic import BaseModel


class MeUser(BaseModel):
    id: str  # public usr_ id, never the integer PK
    email: Optional[str] = None
    name: Optional[str] = None


class MeVoice(BaseModel):
    words_used: int
    words_limit: int
    resets_at: str  # ISO time with +05:30 offset


class MeCleanup(BaseModel):
    used: int
    limit: int


class MeNameUpdate(BaseModel):
    name: str


class MeResponse(BaseModel):
    user: MeUser
    plan: str
    voice: MeVoice
    cleanup: MeCleanup
    streak_days: int
