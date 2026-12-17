from typing import Optional

from pydantic import Field
from pydantic_settings import BaseSettings


class StorageSettings(BaseSettings):
    """S3-compatible object storage for opt-in voice samples.

    All values come from the environment only, so switching between
    Cloudflare R2, AWS S3, or GCS needs env changes alone. Secrets stay
    in .env and must never be logged. All optional: unset = opt-in
    sample saving disabled.
    """

    STORAGE_ENDPOINT: Optional[str] = Field(
        default=None,
        description="S3-compatible endpoint URL (provider-specific)",
    )
    STORAGE_BUCKET: Optional[str] = Field(
        default=None,
        description="Bucket that holds opt-in voice sample audio files",
    )
    STORAGE_KEY: Optional[str] = Field(
        default=None,
        description="Access key id for the storage provider",
    )
    STORAGE_SECRET: Optional[str] = Field(
        default=None,
        description="Secret access key for the storage provider",
    )
    STORAGE_REGION: str = Field(
        default="auto",
        description="Signing region ('auto' for R2; set a real region for AWS S3)",
    )
