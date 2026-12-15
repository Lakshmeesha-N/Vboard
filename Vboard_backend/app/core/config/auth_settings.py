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
    GOOGLE_CLIENT_ID: Optional[str] = Field(
        default=None,
        description="Google OAuth client ID token audience (required for Google login)",
    )
    GOOGLE_CLIENT_IDS: Optional[str] = Field(
        default=None,
        description="Extra Google OAuth client IDs, comma-separated; "
        "combined with GOOGLE_CLIENT_ID (dupes and blanks dropped)",
    )
    REFRESH_TOKEN_DAYS: int = Field(
        default=30,
        description="Refresh token lifetime in days (server setting)",
    )
