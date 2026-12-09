"""Request/response contracts for cloud vision selection and consent."""

from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

CANDIDATE_ID_PATTERN = r"^[A-Za-z0-9_\-]{1,64}$"


class VisionCandidateIn(BaseModel):
    """One device-side candidate.

    Geometry stays on the phone; only an id, mark and redacted label travel.
    """

    model_config = ConfigDict(extra="forbid")

    id: str = Field(pattern=CANDIDATE_ID_PATTERN)
    mark: int = Field(ge=1, le=99, description="Number drawn on the crop next to this candidate")
    kind: Literal["accessibility", "ocr", "visual"]
    label: str | None = Field(
        default=None, max_length=80, description="Already-redacted device label"
    )


class RedactionAttestation(BaseModel):
    """What the phone's on-device redactor reports.

    Defense in depth: the phone also refuses to send.
    """

    model_config = ConfigDict(extra="forbid")

    engine_id: str = Field(max_length=64)
    verified: bool
    ocr_lines_redacted: int = Field(ge=0)
    uncovered_text_ratio: float = Field(ge=0.0, le=1.0)
    redactor_version: str = Field(max_length=32)


class VisionSelectRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    observation_id: str = Field(min_length=1, max_length=128)
    task_key: str = Field(min_length=1, max_length=64, pattern=CANDIDATE_ID_PATTERN)
    goal: str = Field(
        min_length=1, max_length=200, description="Step target text, not the user's speech"
    )
    language: Literal["en", "ta", "hi"] = "en"
    candidates: list[VisionCandidateIn] = Field(min_length=1)
    image_jpeg_base64: str = Field(min_length=1)
    image_width: int = Field(ge=1)
    image_height: int = Field(ge=1)
    redaction: RedactionAttestation
    sensitive_screen: bool = False
    secure_window: bool = False

    @model_validator(mode="after")
    def _unique_ids_and_marks(self) -> VisionSelectRequest:
        ids = [c.id for c in self.candidates]
        marks = [c.mark for c in self.candidates]
        if len(set(ids)) != len(ids):
            raise ValueError("candidate ids must be unique")
        if len(set(marks)) != len(marks):
            raise ValueError("candidate marks must be unique")
        return self


SelectStatus = Literal["selected", "abstain", "refused"]


class VisionSelectResponse(BaseModel):
    status: SelectStatus
    candidate_id: str | None = None
    selection_confidence: float | None = None
    reason: str
    observation_id: str


class VisionConsentIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    granted: bool
    disclosure_version: str = Field(default="", max_length=32)

    @field_validator("disclosure_version")
    @classmethod
    def _strip(cls, v: str) -> str:
        return v.strip()


class VisionConsentOut(BaseModel):
    granted: bool
    disclosure_version: str
    granted_at: datetime | None
    revoked_at: datetime | None
    cloud_enabled: bool = Field(
        description="Server master switch; transmission also needs this true"
    )
