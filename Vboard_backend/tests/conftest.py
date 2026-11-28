"""Test defaults: never inherit the developer's local .env.

The suite verifies default behavior (AUTH_REQUIRED=false). Tests that need
auth opt in explicitly with monkeypatch.
"""

import pytest

from app.core.config import settings


@pytest.fixture(autouse=True)
def _default_config():
    """Force server defaults for the duration of each test."""
    prev_auth = settings.AUTH_REQUIRED
    prev_db_url = settings.DATABASE_URL
    settings.AUTH_REQUIRED = False
    settings.DATABASE_URL = None
    try:
        yield
    finally:
        settings.AUTH_REQUIRED = prev_auth
        settings.DATABASE_URL = prev_db_url
