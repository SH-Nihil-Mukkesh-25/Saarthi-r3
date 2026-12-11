"""Maga port M0: the Tier C switch is OFF unless SAARTHI_MAGA_MODE is set."""
from __future__ import annotations

from app.core.config import Settings


def _settings(**env: str) -> Settings:
    return Settings(database_url="sqlite+aiosqlite://", jwt_secret="x" * 32, **env)  # type: ignore[arg-type]


def test_maga_mode_defaults_off(monkeypatch) -> None:
    monkeypatch.delenv("SAARTHI_MAGA_MODE", raising=False)
    assert _settings().saarthi_maga_mode is False


def test_maga_mode_reads_env(monkeypatch) -> None:
    monkeypatch.setenv("SAARTHI_MAGA_MODE", "1")
    assert _settings().saarthi_maga_mode is True
