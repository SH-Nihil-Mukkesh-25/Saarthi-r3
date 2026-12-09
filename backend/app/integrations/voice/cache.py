"""Disk cache for synthesized TTS clips (raw 16 kHz mono s16le PCM), LRU-evicted by total size."""

from __future__ import annotations

import asyncio
import hashlib
import os
import re
import time
from pathlib import Path

from app.core.logging import get_logger

log = get_logger(__name__)

_KEY_RE = re.compile(r"[0-9a-f]{64}")


def clip_key(*parts: str) -> str:
    """sha256 over every part that changes how a clip sounds.

    Parts: provider, model settings, locale, tone, text.
    """
    return hashlib.sha256("|".join(parts).encode("utf-8")).hexdigest()


class TtsDiskCache:
    """`<key>.pcm` files under `root`.

    Reads refresh a clip's mtime; writes evict the oldest clips past `max_bytes`.
    """

    def __init__(self, root: Path, max_bytes: int) -> None:
        self._root = root
        self._max_bytes = max_bytes
        self._last_stamp_ns = 0
        self._root.mkdir(parents=True, exist_ok=True)

    def path(self, key: str) -> Path | None:
        return self._root / f"{key}.pcm" if _KEY_RE.fullmatch(key) else None

    def _stamp(self, path: Path) -> None:
        # Strictly increasing stamps keep LRU order exact even when the OS clock is coarse.
        now = max(time.time_ns(), self._last_stamp_ns + 1)
        self._last_stamp_ns = now
        os.utime(path, ns=(now, now))

    def _read(self, key: str) -> bytes | None:
        path = self.path(key)
        if path is None or not path.is_file():
            return None
        data = path.read_bytes()
        self._stamp(path)
        return data

    def _write(self, key: str, data: bytes) -> None:
        path = self.path(key)
        if path is None:
            raise ValueError("invalid clip key")
        tmp = path.with_name(f"{key}.{os.getpid()}.{time.time_ns()}.tmp")  # unique per writer
        tmp.write_bytes(data)
        tmp.replace(path)  # readers never see a half-written clip
        self._stamp(path)
        self._evict()

    def _evict(self) -> None:
        clips = sorted(self._root.glob("*.pcm"), key=lambda p: p.stat().st_mtime_ns)
        total = sum(p.stat().st_size for p in clips)
        for clip in clips:
            if total <= self._max_bytes:
                break
            size = clip.stat().st_size
            clip.unlink(missing_ok=True)
            total -= size
            log.info("tts_cache_evicted", bytes=size)

    async def get(self, key: str) -> bytes | None:
        return await asyncio.to_thread(self._read, key)

    async def put(self, key: str, data: bytes) -> None:
        await asyncio.to_thread(self._write, key, data)
