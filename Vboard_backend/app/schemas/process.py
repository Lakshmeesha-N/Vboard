from typing import Optional

from pydantic import BaseModel, Field


class ActionModel(BaseModel):
    """Editing action structure matching client keyboard requirements."""

    action: str = Field(..., description="Action type: insert, replace, or rewrite")
    text: str = Field(..., description="Text content for the action")
    find: Optional[str] = Field(
        default=None, description="Target text to find and replace"
    )
    which: Optional[str] = Field(
        default=None, description="Target occurrence indicator, if any"
    )


class ProcessResponse(BaseModel):
    """Slim action response returned by POST /v1/process."""

    action: Optional[ActionModel] = Field(
        default=None, description="Determined editing action or null"
    )
    note: Optional[str] = Field(
        default=None, description="Fallback reason code, if applicable"
    )
