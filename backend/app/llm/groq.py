"""Groq implementation of LLMClient with model validation, strict schemas, and caching."""
from __future__ import annotations

import base64
import json
import time
from collections import deque
from collections.abc import Callable
from contextvars import ContextVar
from dataclasses import dataclass, field
from typing import Any, cast

import httpx

from app.core.config import get_settings
from app.core.logging import get_logger
from app.integrations.embedder import GroqRateLimitedError, _is_rate_limit_error
from app.llm.schemas import to_strict_json_schema
from app.llm.types import LlmHealthState, LlmTier, ReasoningEffort

log = get_logger(__name__)

_DEFAULT_SYSTEM_PREFIX = (
    "You are Saarthi AI. Respond strictly according to the requested format and rules."
)

_turn_usage_var: ContextVar[dict[str, int] | None] = ContextVar(
    "saarthi_groq_turn_usage", default=None
)


def reset_turn_usage() -> None:
    """Reset per-turn Groq usage accumulator for the current async task."""
    _turn_usage_var.set({
        "prompt_tokens": 0,
        "completion_tokens": 0,
        "total_tokens": 0,
        "calls": 0,
        "rate_limit_hits": 0,
        "fallback_switches": 0,
    })


def get_turn_usage() -> dict[str, int]:
    """Return per-turn Groq usage counters."""
    cur = _turn_usage_var.get()
    if cur is None:
        return {
            "prompt_tokens": 0,
            "completion_tokens": 0,
            "total_tokens": 0,
            "calls": 0,
            "rate_limit_hits": 0,
            "fallback_switches": 0,
        }
    return dict(cur)


def _bump_turn_usage(key: str, amount: int) -> None:
    cur = _turn_usage_var.get()
    if cur is not None:
        cur[key] = cur.get(key, 0) + amount


@dataclass
class _ModelBucket:
    model_id: str
    tpm_limit: int = 10_000
    rpm_limit: int = 30
    tokens_remaining: float = 0.0
    clock: Callable[[], float] = time.monotonic
    last_refill: float | None = None
    cooldown_until: float = 0.0
    req_times: deque[float] = field(default_factory=deque)

    def __post_init__(self) -> None:
        if self.tokens_remaining <= 0.0:
            self.tokens_remaining = float(self.tpm_limit)
        if self.last_refill is None:
            self.last_refill = self.clock()

    def refill(self, now: float | None = None) -> None:
        t = self.clock() if now is None else now
        refill_at = t if self.last_refill is None else self.last_refill
        dt = max(0.0, t - refill_at)
        if dt > 0:
            self.tokens_remaining = min(
                float(self.tpm_limit),
                self.tokens_remaining + dt * (self.tpm_limit / 60.0),
            )
            self.last_refill = t
        while self.req_times and t - self.req_times[0] >= 60.0:
            self.req_times.popleft()

    def has_budget(self, est_tokens: int, now: float | None = None) -> bool:
        t = self.clock() if now is None else now
        self.refill(t)
        if t < self.cooldown_until:
            return False
        if len(self.req_times) >= self.rpm_limit:
            return False
        return self.tokens_remaining >= float(max(1, est_tokens))

    def consume(self, tokens: int, *, record_req: bool = True, now: float | None = None) -> None:
        t = self.clock() if now is None else now
        self.refill(t)
        self.tokens_remaining = max(0.0, self.tokens_remaining - float(max(0, tokens)))
        if record_req:
            self.req_times.append(t)

    def set_cooldown(self, retry_after: float, now: float | None = None) -> None:
        t = self.clock() if now is None else now
        self.cooldown_until = max(self.cooldown_until, t + max(0.5, min(retry_after, 60.0)))

    def cooldown_remaining(self, now: float | None = None) -> float:
        t = self.clock() if now is None else now
        return round(max(0.0, self.cooldown_until - t), 2)


def strip_json_fences(raw_text: str) -> str:
    text = raw_text.strip()
    if text.startswith("```"):
        lines = text.splitlines()
        if lines and lines[0].startswith("```"):
            lines = lines[1:]
        if lines and lines[-1].strip() == "```":
            lines = lines[:-1]
        text = "\n".join(lines).strip()
    return text


def has_usable_groq_key(api_key: str) -> bool:
    clean = (api_key or "").strip()
    return bool(clean) and clean not in ("dev-placeholder", "ci-placeholder")


def _message_text(data: dict[str, Any]) -> str:
    """Assistant text of the first choice of a chat completion body ("" when absent)."""
    choices = data.get("choices") or []
    if not choices:
        return ""
    message = choices[0].get("message") or {}
    content = message.get("content")
    if isinstance(content, str):
        return content.strip()
    if isinstance(content, list):
        parts = [str(p.get("text", "")) for p in content if isinstance(p, dict)]
        return "".join(parts).strip()
    return ""


@dataclass
class VisionSelectRaw:
    """Raw outcome of one cloud vision selection call (no image, no prompt kept)."""

    text: str
    model: str
    prompt_tokens: int = 0
    completion_tokens: int = 0


def _parse_csv_models(raw: str) -> list[str]:
    return [m.strip() for m in raw.split(",") if m.strip()]


class GroqLLMClient:
    """Groq OpenAI-compatible REST client with buckets, Retry-After cooldowns, and failover."""

    def __init__(self, clock: Callable[[], float] = time.monotonic) -> None:
        self._clock = clock
        self._health: LlmHealthState | None = None
        self._buckets: dict[str, _ModelBucket] = {}
        self._metrics: dict[str, Any] = {
            "calls_total": 0,
            "prompt_tokens": 0,
            "completion_tokens": 0,
            "total_tokens": 0,
            "rate_limit_hits": 0,
            "fallback_switches": 0,
            "calls_by_model": {},
        }

    def _bucket_for(self, model_id: str) -> _ModelBucket:
        if model_id not in self._buckets:
            low = model_id.lower()
            tpm = 6_000 if "120b" in low else (12_000 if "20b" in low else 10_000)
            self._buckets[model_id] = _ModelBucket(
                model_id=model_id,
                tpm_limit=tpm,
                clock=self._clock,
                last_refill=self._clock(),
            )
        return self._buckets[model_id]

    def consume_tokens(self, model_id: str, tokens: int) -> None:
        """Consume token budget on a model bucket (useful for quota shaping and tests)."""
        self._bucket_for(model_id).consume(tokens, record_req=False)

    def metrics_snapshot(self) -> dict[str, Any]:
        """Return PII-free aggregate request, token, rate-limit, and bucket telemetry."""
        now = self._clock()
        buckets_out: dict[str, dict[str, Any]] = {}
        for mid, b in self._buckets.items():
            b.refill(now)
            buckets_out[mid] = {
                "tokens_remaining": int(b.tokens_remaining),
                "rpm_used": len(b.req_times),
                "cooldown_remaining_s": b.cooldown_remaining(now),
            }
        return {
            "calls_total": int(self._metrics["calls_total"]),
            "prompt_tokens": int(self._metrics["prompt_tokens"]),
            "completion_tokens": int(self._metrics["completion_tokens"]),
            "total_tokens": int(self._metrics["total_tokens"]),
            "rate_limit_hits": int(self._metrics["rate_limit_hits"]),
            "fallback_switches": int(self._metrics["fallback_switches"]),
            "calls_by_model": dict(self._metrics["calls_by_model"]),
            "buckets": buckets_out,
        }

    def _default_health_from_settings(self) -> LlmHealthState:
        settings = get_settings()
        if not has_usable_groq_key(settings.groq_api_key):
            return LlmHealthState(
                status="missing_key",
                active_models={
                    "fast": settings.llm_fast_model,
                    "reasoning": settings.llm_reasoning_model,
                    "vision": None,
                },
                vision_enabled=False,
            )
        return LlmHealthState(
            status="ok",
            active_models={
                "fast": settings.llm_fast_model,
                "reasoning": settings.llm_reasoning_model,
                "vision": settings.llm_vision_model or None,
            },
            vision_enabled=bool(settings.llm_vision_model),
        )

    def health_state(self) -> LlmHealthState:
        settings = get_settings()
        if not has_usable_groq_key(settings.groq_api_key):
            return LlmHealthState(
                status="missing_key",
                active_models={
                    "fast": settings.llm_fast_model,
                    "reasoning": settings.llm_reasoning_model,
                    "vision": None,
                },
                vision_enabled=False,
                last_checked_at=self._health.last_checked_at if self._health else None,
            )
        if self._health is None:
            return self._default_health_from_settings()
        return self._health

    @staticmethod
    def _pick_model(
        primary: str,
        fallbacks: list[str],
        available: set[str],
    ) -> str | None:
        for cand in [primary, *fallbacks]:
            if cand and cand in available:
                return cand
        return None

    async def validate_models(self) -> LlmHealthState:
        settings = get_settings()
        if not has_usable_groq_key(settings.groq_api_key):
            self._health = self._default_health_from_settings()
            return self._health

        url = f"{settings.groq_base_url.rstrip('/')}/models"
        headers = {"Authorization": f"Bearer {settings.groq_api_key}"}
        try:
            async with httpx.AsyncClient(timeout=3.0) as client:
                resp = await client.get(url, headers=headers)
            if resp.status_code == 429:
                self._health = LlmHealthState(
                    status="rate_limited",
                    active_models=self._default_health_from_settings().active_models,
                    vision_enabled=bool(settings.llm_vision_model),
                    last_checked_at=time.time(),
                )
                return self._health
            if resp.status_code in (401, 403):
                self._health = LlmHealthState(
                    status="missing_key",
                    active_models={"fast": None, "reasoning": None, "vision": None},
                    vision_enabled=False,
                    last_checked_at=time.time(),
                )
                return self._health
            resp.raise_for_status()
            data = resp.json()
            ids = sorted(
                {
                    str(m.get("id", "")).strip()
                    for m in (data.get("data") or [])
                    if isinstance(m, dict) and str(m.get("id", "")).strip()
                }
            )
            avail_set = set(ids)
            fast = self._pick_model(
                settings.llm_fast_model,
                _parse_csv_models(settings.llm_fast_fallbacks),
                avail_set,
            )
            reasoning = self._pick_model(
                settings.llm_reasoning_model,
                _parse_csv_models(settings.llm_reasoning_fallbacks),
                avail_set,
            )
            vision = self._pick_model(
                settings.llm_vision_model,
                _parse_csv_models(settings.llm_vision_fallbacks),
                avail_set,
            )
            core_ok = fast is not None and reasoning is not None
            self._health = LlmHealthState(
                status="ok" if core_ok else "model_unavailable",
                active_models={"fast": fast, "reasoning": reasoning, "vision": vision},
                vision_enabled=vision is not None,
                available_models=ids,
                last_checked_at=time.time(),
            )
            if not vision:
                log.warning("groq_vision_model_unavailable", configured=settings.llm_vision_model)
            return self._health
        except Exception as exc:
            log.warning("groq_models_validation_failed", error=type(exc).__name__)
            self._health = LlmHealthState(
                status="down",
                active_models=self._default_health_from_settings().active_models,
                vision_enabled=bool(settings.llm_vision_model),
                last_checked_at=time.time(),
            )
            return self._health

    def _model_for_tier(self, tier: LlmTier) -> str | None:
        settings = get_settings()
        if self._health is not None and self._health.active_models.get(tier):
            return self._health.active_models[tier]
        if tier == "fast":
            return settings.llm_fast_model
        if tier == "reasoning":
            return settings.llm_reasoning_model
        if tier == "vision":
            if self._health is not None and not self._health.vision_enabled:
                return None
            return settings.llm_vision_model or None
        return settings.llm_fast_model

    @staticmethod
    def _supports_strict_schema(model_id: str) -> bool:
        low = model_id.lower()
        return low.startswith("openai/gpt-oss") or "gpt-oss" in low

    @staticmethod
    def _supports_reasoning_effort(model_id: str) -> bool:
        low = model_id.lower()
        return "gpt-oss" in low or low.startswith("qwen/")

    def _candidate_models(self, tier: LlmTier) -> list[str]:
        settings = get_settings()
        primary = self._model_for_tier(tier)
        if not primary:
            return []
        if tier == "reasoning":
            extra = _parse_csv_models(settings.llm_reasoning_fallbacks) + [
                settings.llm_fast_model,
                *_parse_csv_models(settings.llm_fast_fallbacks),
            ]
        elif tier == "fast":
            extra = _parse_csv_models(settings.llm_fast_fallbacks) + [
                settings.llm_reasoning_model,
            ]
        else:
            extra = _parse_csv_models(settings.llm_vision_fallbacks)
        seen: list[str] = []
        for m in [primary, *extra]:
            if m and m not in seen:
                seen.append(m)
        return seen

    @staticmethod
    def _parse_retry_after(resp: Any) -> float:
        headers = getattr(resp, "headers", None)
        raw = headers.get("retry-after") if headers and hasattr(headers, "get") else None
        if raw is None and headers and hasattr(headers, "get"):
            raw = headers.get("Retry-After")
        if isinstance(raw, (int, float)):
            return max(0.5, min(float(raw), 60.0))
        if isinstance(raw, str):
            try:
                return max(0.5, min(float(raw.strip()), 60.0))
            except ValueError:
                pass
        return 5.0

    def _record_usage(self, model_id: str, data: Any) -> None:
        self._metrics["calls_total"] += 1
        by_model = cast(dict[str, int], self._metrics["calls_by_model"])
        by_model[model_id] = by_model.get(model_id, 0) + 1
        _bump_turn_usage("calls", 1)
        usage = data.get("usage") if isinstance(data, dict) else None
        if not isinstance(usage, dict):
            self._bucket_for(model_id).consume(0, record_req=True)
            return
        pt = int(usage.get("prompt_tokens") or 0)
        ct = int(usage.get("completion_tokens") or 0)
        tt = int(usage.get("total_tokens") or (pt + ct))
        self._metrics["prompt_tokens"] += pt
        self._metrics["completion_tokens"] += ct
        self._metrics["total_tokens"] += tt
        _bump_turn_usage("prompt_tokens", pt)
        _bump_turn_usage("completion_tokens", ct)
        _bump_turn_usage("total_tokens", tt)
        self._bucket_for(model_id).consume(tt, record_req=True)

    async def _post_chat(
        self,
        *,
        payload: dict[str, Any],
        timeout_seconds: float,
    ) -> str:
        data = await self._post_chat_data(payload=payload, timeout_seconds=timeout_seconds)
        return _message_text(data)

    async def _post_chat_data(
        self,
        *,
        payload: dict[str, Any],
        timeout_seconds: float,
    ) -> dict[str, Any]:
        """One chat completion; raises on 429 / HTTP errors. Returns the decoded response body."""
        settings = get_settings()
        url = f"{settings.groq_base_url.rstrip('/')}/chat/completions"
        headers = {
            "Authorization": f"Bearer {settings.groq_api_key}",
            "Content-Type": "application/json",
        }
        model_id = str(payload.get("model") or "")
        async with httpx.AsyncClient(timeout=timeout_seconds) as client:
            resp = await client.post(url, headers=headers, json=payload)
        if resp.status_code == 429:
            retry_after = self._parse_retry_after(resp)
            if model_id:
                self._bucket_for(model_id).set_cooldown(retry_after)
            self._metrics["rate_limit_hits"] += 1
            _bump_turn_usage("rate_limit_hits", 1)
            raise GroqRateLimitedError("Groq 429", retry_after=retry_after, model=model_id)
        resp.raise_for_status()
        data = resp.json()
        if model_id:
            self._record_usage(model_id, data)
        return data if isinstance(data, dict) else {}

    async def _run_with_model_failover(
        self,
        *,
        tier: LlmTier,
        est_tokens: int,
        timeout: float,
        build_payload: Callable[[str], dict[str, Any]],
    ) -> tuple[str, str]:
        candidates = self._candidate_models(tier)
        if not candidates:
            return "", ""
        now = self._clock()
        ordered = [m for m in candidates if self._bucket_for(m).has_budget(est_tokens, now)]
        if not ordered:
            # When every candidate is actively in HTTP 429 cooldown, fail cleanly
            cooldowns = [self._bucket_for(m).cooldown_remaining(now) for m in candidates]
            if min(cooldowns) > 0:
                raise GroqRateLimitedError(
                    "All candidate models in cooldown",
                    retry_after=min(cooldowns),
                    model=candidates[0],
                )
            ordered = candidates
        if ordered[0] != candidates[0]:
            self._metrics["fallback_switches"] += 1
            _bump_turn_usage("fallback_switches", 1)

        last_rl: GroqRateLimitedError | None = None
        for idx, model_id in enumerate(ordered):
            if idx > 0:
                self._metrics["fallback_switches"] += 1
                _bump_turn_usage("fallback_switches", 1)
            payload = build_payload(model_id)
            try:
                raw_text = await self._post_chat(payload=payload, timeout_seconds=timeout)
                return raw_text, model_id
            except GroqRateLimitedError as exc:
                last_rl = exc
                log.warning(
                    "groq_rate_limited_failover",
                    model=model_id,
                    retry_after=exc.retry_after,
                )
                continue
            except StopAsyncIteration:
                # Single-response AsyncMock exhausted on failover attempt
                break
        if last_rl is not None:
            raise last_rl
        return "", ordered[0]

    async def structured(
        self,
        prompt: str,
        response_schema: dict[str, Any],
        *,
        tier: LlmTier = "fast",
        timeout_seconds: float | None = None,
        reasoning_effort: ReasoningEffort | None = None,
        system_prefix: str | None = None,
        schema_name: str = "response",
    ) -> dict[str, Any] | None:
        settings = get_settings()
        if not has_usable_groq_key(settings.groq_api_key):
            return None
        model_id = self._model_for_tier(tier)
        if not model_id:
            return None

        timeout = timeout_seconds or (
            settings.llm_intent_timeout_seconds
            if tier == "fast"
            else settings.llm_plan_timeout_seconds
        )
        est_tokens = max(64, len(prompt) // 4 + 200)
        static_prefix = (system_prefix or _DEFAULT_SYSTEM_PREFIX).strip()
        effort = reasoning_effort or ("low" if tier == "fast" else "medium")

        def _build_payload(mid: str) -> dict[str, Any]:
            if self._supports_strict_schema(mid):
                strict_schema = to_strict_json_schema(response_schema)
                resp_format: dict[str, Any] = {
                    "type": "json_schema",
                    "json_schema": {
                        "name": schema_name,
                        "strict": True,
                        "schema": strict_schema,
                    },
                }
                sys_content = static_prefix
            else:
                schema_compact = json.dumps(response_schema, separators=(",", ":"))
                resp_format = {"type": "json_object"}
                sys_content = (
                    f"{static_prefix}\n\n"
                    "Respond with a single valid JSON object matching this schema:\n"
                    f"{schema_compact}"
                )
            p: dict[str, Any] = {
                "model": mid,
                "temperature": settings.groq_temperature,
                "response_format": resp_format,
                "messages": [
                    {"role": "system", "content": sys_content},
                    {"role": "user", "content": prompt},
                ],
            }
            if self._supports_reasoning_effort(mid):
                p["reasoning_effort"] = effort
                p["include_reasoning"] = False
            return p

        last_model = model_id
        try:
            try:
                raw_text, last_model = await self._run_with_model_failover(
                    tier=tier,
                    est_tokens=est_tokens,
                    timeout=timeout,
                    build_payload=_build_payload,
                )
            except httpx.HTTPStatusError as http_exc:
                # Fallback gracefully to json_object if strict json_schema rejected (HTTP 400)
                if (
                    self._supports_strict_schema(last_model)
                    and http_exc.response.status_code == 400
                ):
                    schema_compact = json.dumps(response_schema, separators=(",", ":"))
                    fallback_system = (
                        f"{static_prefix}\n\n"
                        "Respond with a single valid JSON object matching this schema:\n"
                        f"{schema_compact}"
                    )
                    payload = _build_payload(last_model)
                    payload["response_format"] = {"type": "json_object"}
                    payload["messages"] = [
                        {"role": "system", "content": fallback_system},
                        {"role": "user", "content": prompt},
                    ]
                    raw_text = await self._post_chat(payload=payload, timeout_seconds=timeout)
                else:
                    raise

            if not raw_text:
                return None
            try:
                parsed = json.loads(strip_json_fences(raw_text))
                return cast(dict[str, Any], parsed) if isinstance(parsed, dict) else None
            except json.JSONDecodeError as e:
                log.warning("groq_invalid_json", error=str(e), model=last_model)
                retry_payload = _build_payload(last_model)
                retry_payload["response_format"] = {"type": "json_object"}
                retry_payload["messages"] = [
                    retry_payload["messages"][0],
                    {
                        "role": "user",
                        "content": (
                            f"{prompt}\n\nYour previous response was not valid JSON. "
                            f"Error: {e}. Please respond with valid JSON only."
                        ),
                    },
                ]
                retry_text = await self._post_chat(payload=retry_payload, timeout_seconds=timeout)
                if not retry_text:
                    return None
                parsed_retry = json.loads(strip_json_fences(retry_text))
                return (
                    cast(dict[str, Any], parsed_retry) if isinstance(parsed_retry, dict) else None
                )
        except GroqRateLimitedError:
            log.warning("groq_rate_limited", model=last_model)
            raise
        except httpx.TimeoutException:
            log.warning("groq_timeout", timeout_seconds=timeout, model=last_model)
            return None
        except Exception as exc:
            if _is_rate_limit_error(exc):
                log.warning("groq_rate_limited", model=last_model)
                raise GroqRateLimitedError("Groq 429", model=last_model) from exc
            log.error("groq_error", error_type=type(exc).__name__, model=last_model)
            return None

    async def text(
        self,
        prompt: str,
        *,
        tier: LlmTier = "fast",
        timeout_seconds: float | None = None,
        temperature: float = 0.2,
        reasoning_effort: ReasoningEffort | None = None,
        system_prefix: str | None = None,
    ) -> str:
        settings = get_settings()
        if not has_usable_groq_key(settings.groq_api_key):
            return ""
        model_id = self._model_for_tier(tier)
        if not model_id:
            return ""
        timeout = timeout_seconds or settings.llm_resolve_timeout_seconds
        messages: list[dict[str, Any]] = []
        if system_prefix:
            messages.append({"role": "system", "content": system_prefix.strip()})
        messages.append({"role": "user", "content": prompt})
        est_tokens = max(48, len(prompt) // 4 + 160)

        def _build_text_payload(mid: str) -> dict[str, Any]:
            p: dict[str, Any] = {
                "model": mid,
                "temperature": temperature,
                "messages": messages,
            }
            if self._supports_reasoning_effort(mid):
                p["reasoning_effort"] = reasoning_effort or "low"
                p["include_reasoning"] = False
            return p

        try:
            text_out, _ = await self._run_with_model_failover(
                tier=tier,
                est_tokens=est_tokens,
                timeout=timeout,
                build_payload=_build_text_payload,
            )
            return text_out
        except GroqRateLimitedError:
            log.warning("groq_text_rate_limited", model=model_id)
            raise
        except Exception as exc:
            if _is_rate_limit_error(exc):
                log.warning("groq_text_rate_limited", model=model_id)
                raise GroqRateLimitedError("Groq 429", model=model_id) from exc
            log.warning("groq_text_failed", error=type(exc).__name__, model=model_id)
            return ""

    async def vision_select(
        self,
        prompt: str,
        image_jpeg: bytes,
        *,
        timeout_seconds: float,
        max_output_tokens: int,
        reasoning_effort: str,
    ) -> VisionSelectRaw:
        """Visual intelligence Phase 3: one structured-JSON vision call.

        No retries, no model failover. Raises GroqRateLimitedError on 429 (or while the model
        is in 429 cooldown) and httpx errors on transport/HTTP failure; the caller turns every
        failure into an abstention.
        """
        model_id = self._model_for_tier("vision")
        if not model_id:
            raise ValueError("no vision model configured")
        now = self._clock()
        cooldown = self._bucket_for(model_id).cooldown_remaining(now)
        if cooldown > 0:
            raise GroqRateLimitedError(
                "vision model in cooldown", retry_after=cooldown, model=model_id
            )
        image_b64 = base64.b64encode(image_jpeg).decode("ascii")
        payload: dict[str, Any] = {
            "model": model_id,
            "temperature": get_settings().groq_temperature,
            "response_format": {"type": "json_object"},
            "max_completion_tokens": max_output_tokens,
            "messages": [
                {
                    "role": "user",
                    "content": [
                        {"type": "text", "text": prompt},
                        {
                            "type": "image_url",
                            "image_url": {"url": f"data:image/jpeg;base64,{image_b64}"},
                        },
                    ],
                }
            ],
        }
        if self._supports_reasoning_effort(model_id):
            payload["reasoning_effort"] = reasoning_effort
            # JSON mode requires parsed/hidden reasoning on Groq; hidden keeps output to the answer.
            payload["reasoning_format"] = "hidden"
        data = await self._post_chat_data(payload=payload, timeout_seconds=timeout_seconds)
        usage_raw = data.get("usage")
        usage: dict[str, Any] = usage_raw if isinstance(usage_raw, dict) else {}
        return VisionSelectRaw(
            text=_message_text(data),
            model=model_id,
            prompt_tokens=int(usage.get("prompt_tokens") or 0),
            completion_tokens=int(usage.get("completion_tokens") or 0),
        )

    async def vision(
        self,
        prompt: str,
        image_bytes: bytes,
        mark_to_element_id: dict[int, str],
        *,
        timeout_seconds: float | None = None,
        system_prefix: str | None = None,
    ) -> dict[str, Any] | None:
        settings = get_settings()
        if not has_usable_groq_key(settings.groq_api_key) or not image_bytes:
            return None
        model_id = self._model_for_tier("vision")
        if not model_id:
            return None
        timeout = timeout_seconds or settings.llm_resolve_timeout_seconds
        image_b64 = base64.b64encode(image_bytes).decode("ascii")
        messages: list[dict[str, Any]] = []
        if system_prefix:
            messages.append({"role": "system", "content": system_prefix.strip()})
        messages.append(
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": prompt},
                    {
                        "type": "image_url",
                        "image_url": {"url": f"data:image/jpeg;base64,{image_b64}"},
                    },
                ],
            }
        )
        payload: dict[str, Any] = {
            "model": model_id,
            "temperature": settings.groq_temperature,
            "response_format": {"type": "json_object"},
            "messages": messages,
        }
        try:
            raw_text = await self._post_chat(payload=payload, timeout_seconds=timeout)
            if not raw_text:
                return None
            parsed = json.loads(strip_json_fences(raw_text))
            if isinstance(parsed, dict) and "mark_number" in parsed and "element_id" not in parsed:
                mark = parsed.pop("mark_number")
                if isinstance(mark, int) and mark in mark_to_element_id:
                    parsed["element_id"] = mark_to_element_id[mark]
            return cast(dict[str, Any], parsed) if isinstance(parsed, dict) else None
        except GroqRateLimitedError:
            log.warning("groq_vision_rate_limited", model=model_id)
            raise
        except Exception as exc:
            if _is_rate_limit_error(exc):
                log.warning("groq_vision_rate_limited", model=model_id)
                raise GroqRateLimitedError("Groq 429") from exc
            log.warning("vision_fallback_call_failed", error=type(exc).__name__, model=model_id)
            return None
