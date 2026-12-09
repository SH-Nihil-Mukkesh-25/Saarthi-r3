"""Disk cache for synthesized PCM clips: keys, round trip, LRU eviction."""

from __future__ import annotations

import hashlib
from pathlib import Path

from app.integrations.voice.cache import TtsDiskCache, clip_key


def test_clip_key_is_sha256_over_all_parts() -> None:
    expected = hashlib.sha256(b"sarvam|bulbul:v4-flash|ta-IN|0.85|Tap").hexdigest()
    assert clip_key("sarvam", "bulbul:v4-flash", "ta-IN", "0.85", "Tap") == expected


def test_clip_key_changes_when_any_part_changes() -> None:
    base = clip_key("sarvam", "m", "ta-IN", "0.85", "Tap")
    assert clip_key("elevenlabs", "m", "ta-IN", "0.85", "Tap") != base
    assert clip_key("sarvam", "m", "ta-IN", "0.7", "Tap") != base
    assert clip_key("sarvam", "m", "hi-IN", "0.85", "Tap") != base


async def test_put_then_get_round_trip(tmp_path: Path) -> None:
    cache = TtsDiskCache(tmp_path, max_bytes=10_000)
    key = clip_key("a")
    await cache.put(key, b"\x01\x02\x03\x04")
    assert await cache.get(key) == b"\x01\x02\x03\x04"
    assert (tmp_path / f"{key}.pcm").is_file()


async def test_missing_clip_returns_none(tmp_path: Path) -> None:
    cache = TtsDiskCache(tmp_path, max_bytes=10_000)
    assert await cache.get(clip_key("missing")) is None


async def test_non_hex_key_is_rejected(tmp_path: Path) -> None:
    cache = TtsDiskCache(tmp_path, max_bytes=10_000)
    assert await cache.get("../../etc/passwd") is None
    assert cache.path("../x") is None


async def test_eviction_drops_least_recently_used_clip(tmp_path: Path) -> None:
    cache = TtsDiskCache(tmp_path, max_bytes=250)
    a, b, c = clip_key("a"), clip_key("b"), clip_key("c")
    await cache.put(a, b"x" * 100)
    await cache.put(b, b"y" * 100)
    assert await cache.get(a) is not None  # a is now more recent than b
    await cache.put(c, b"z" * 100)
    assert await cache.get(b) is None
    assert await cache.get(a) is not None
    assert await cache.get(c) is not None
