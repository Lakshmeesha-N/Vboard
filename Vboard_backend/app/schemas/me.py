from typing import Optional

from pydantic import BaseModel, ConfigDict


class MeUser(BaseModel):
    id: str  # public usr_ id, never the integer PK
    email: Optional[str] = None
    name: Optional[str] = None
    training_consent: bool = False
    consent_updated_at: Optional[str] = None  # ISO string or null
    data_delete_requested_at: Optional[str] = None  # ISO string or null


class MeVoice(BaseModel):
    words_used: int
    words_limit: int
    resets_at: str  # ISO time with +05:30 offset


class MeCleanup(BaseModel):
    used: int
    limit: int


class MeNameUpdate(BaseModel):
    name: str


class MeConsentUpdate(BaseModel):
    # Strict: only a JSON true/false is accepted; "yes"/1/etc. -> 422.
    model_config = ConfigDict(strict=True)

    training_consent: bool


class MeConsentResponse(BaseModel):
    training_consent: bool


class MeDataDeleteResponse(BaseModel):
    # Endpoint only records the request; deletion counts stay 0 here.
    # Actual file/row deletion is handled later by the team.
    deleted_files: int
    deleted_rows: int
    failed: int
    deletion_requested: bool = True
    requested_at: Optional[str] = None  # ISO string


class MeResponse(BaseModel):
    user: MeUser
    plan: str
    voice: MeVoice
    cleanup: MeCleanup
    streak_days: int
