from typing import Optional

from pydantic import Field
from pydantic_settings import BaseSettings


class AuthSettings(BaseSettings):
    """JWT access-token settings. Secrets stay in .env and must never be logged."""

    JWT_SECRET: Optional[str] = Field(
        default=None,
        description=(
            "HMAC secret for verifying access JWTs (required when AUTH_REQUIRED=true)"
        ),
    )
    JWT_ALGORITHM: str = Field(
        default="HS256",
        description="JWT signing algorithm",
    )
    JWT_ACCESS_MINUTES: int = Field(
        default=15,
        description="Access token lifetime in minutes (short-lived)",
    )
