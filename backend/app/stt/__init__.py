"""STT engines: factory + interface."""
from __future__ import annotations

from .base import SttEngine, TranscriptResult

__all__ = ["SttEngine", "TranscriptResult", "create_engine"]


def create_engine(settings) -> SttEngine:
    """Build the engine selected by STT_ENGINE.

    Imports are deferred so stub mode never touches the whisper module.
    """
    if settings.stt_engine == "stub":
        from .stub_engine import StubEngine

        return StubEngine()
    if settings.stt_engine == "whisper":
        from .whisper_engine import WhisperEngine

        return WhisperEngine(settings.whisper_model)
    raise ValueError(
        f"unknown STT_ENGINE {settings.stt_engine!r} (expected 'whisper' or 'stub')"
    )
