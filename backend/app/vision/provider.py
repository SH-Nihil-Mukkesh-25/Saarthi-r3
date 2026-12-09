"""Vision providers: Groq-hosted Qwen (live) and a deterministic keyless mock (tests, keyless dev).

A provider returns raw model text plus token usage, or raises VisionProviderError
with a reason code.
No provider retries; one call per reserved escalation.
"""

from __future__ import annotations

import asyncio
import json
from dataclasses import dataclass
from enum import StrEnum
from typing import Protocol

import httpx

from app.core.config import get_settings
from app.integrations.embedder import GroqRateLimitedError


@dataclass(frozen=True)
class ProviderReply:
    text: str
    model: str
    input_tokens: int = 0
    output_tokens: int = 0


class VisionProviderError(Exception):
    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


class VisionProvider(Protocol):
    name: str

    async def complete(
        self, prompt: str, image_jpeg: bytes, candidate_ids: list[str]
    ) -> ProviderReply: ...


class GroqQwenVisionProvider:
    """Qwen vision through the existing Groq client: low reasoning, JSON mode, no retries."""

    name = "groq-qwen"

    async def complete(
        self, prompt: str, image_jpeg: bytes, candidate_ids: list[str]
    ) -> ProviderReply:
        del candidate_ids
        from app.llm.factory import get_llm_client

        settings = get_settings()
        client = get_llm_client()
        select = getattr(client, "vision_select", None)
        if select is None:
            raise VisionProviderError("provider_unavailable")
        try:
            raw = await asyncio.wait_for(
                select(
                    prompt,
                    image_jpeg,
                    timeout_seconds=settings.vision_timeout_seconds,
                    max_output_tokens=settings.vision_max_output_tokens,
                    reasoning_effort=settings.vision_reasoning_effort,
                ),
                timeout=settings.vision_timeout_seconds + 0.5,
            )
        except GroqRateLimitedError as exc:
            raise VisionProviderError("rate_limited") from exc
        except (TimeoutError, httpx.TimeoutException) as exc:
            raise VisionProviderError("timeout") from exc
        except httpx.HTTPStatusError as exc:
            code = exc.response.status_code
            raise VisionProviderError(
                "provider_bad_request" if code == 400 else "provider_http_error"
            ) from exc
        except httpx.HTTPError as exc:
            raise VisionProviderError("network_error") from exc
        except ValueError as exc:
            raise VisionProviderError("provider_unavailable") from exc
        return ProviderReply(raw.text, raw.model, raw.prompt_tokens, raw.completion_tokens)


class MockMode(StrEnum):
    FIRST = "first"  # picks the first submitted candidate
    ABSTAIN = "abstain"  # {"candidate_id": null}
    MALFORMED = "malformed"  # not JSON
    UNKNOWN_ID = "unknown_id"
    COORDINATES = "coordinates"  # tries to return a box instead of an id
    TIMEOUT = "timeout"
    RATE_LIMIT = "rate_limit"
    NETWORK = "network"
    BAD_REQUEST = "bad_request"


class MockVisionProvider:
    """Deterministic, keyless. Never calls the network. Counts calls for tests."""

    name = "mock"

    def __init__(self, mode: MockMode = MockMode.ABSTAIN, pick: str | None = None) -> None:
        self.mode = mode
        self.pick = pick
        self.calls = 0

    async def complete(
        self, prompt: str, image_jpeg: bytes, candidate_ids: list[str]
    ) -> ProviderReply:
        del prompt, image_jpeg
        self.calls += 1
        errors = {
            MockMode.TIMEOUT: "timeout",
            MockMode.RATE_LIMIT: "rate_limited",
            MockMode.NETWORK: "network_error",
            MockMode.BAD_REQUEST: "provider_bad_request",
        }
        if self.mode in errors:
            raise VisionProviderError(errors[self.mode])
        if self.mode == MockMode.MALFORMED:
            text = "I think it is the blue button"
        elif self.mode == MockMode.UNKNOWN_ID:
            text = json.dumps({"candidate_id": "not-submitted", "confidence": 0.9})
        elif self.mode == MockMode.COORDINATES:
            text = json.dumps(
                {"candidate_id": None, "x": 120, "y": 640, "bbox": [100, 600, 140, 680]}
            )
        elif self.mode == MockMode.FIRST and candidate_ids:
            text = json.dumps({"candidate_id": self.pick or candidate_ids[0], "confidence": 0.8})
        else:
            text = json.dumps({"candidate_id": None, "confidence": 0.0})
        return ProviderReply(text=text, model="mock-vision", input_tokens=2048, output_tokens=12)


_override: VisionProvider | None = None


def set_vision_provider(provider: VisionProvider | None) -> None:
    """Test hook: force a provider (None restores the default choice)."""
    global _override
    _override = provider


def get_vision_provider() -> VisionProvider:
    if _override is not None:
        return _override
    from app.llm.groq import has_usable_groq_key

    settings = get_settings()
    if settings.saarthi_mock:
        return MockVisionProvider(MockMode.FIRST)
    if not has_usable_groq_key(settings.groq_api_key):
        # Keyless: never invent a selection.
        return MockVisionProvider(MockMode.ABSTAIN)
    return GroqQwenVisionProvider()
