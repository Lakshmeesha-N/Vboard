from typing import Optional

from pydantic import BaseModel


class GoogleLoginRequest(BaseModel):
    id_token: str
    device_id: Optional[str] = None
    app_version: Optional[str] = None


class AuthUser(BaseModel):
    id: str  # public usr_ id, never the integer PK
    email: Optional[str] = None
    name: Optional[str] = None


class AuthTokensResponse(BaseModel):
    access_token: str
    refresh_token: str
    expires_in: int  # access token lifetime in seconds
    user: AuthUser


class RefreshRequest(BaseModel):
    refresh_token: str
    device_id: Optional[str] = None


class LogoutRequest(BaseModel):
    device_id: Optional[str] = None
