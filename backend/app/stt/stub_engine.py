"""Stub STT engine for the walking skeleton, smoke tests and CI.

Must never import faster_whisper — stub mode has to start instantly and run
in environments without model weights.
"""
from __future__ import annotations

from .base import SttEngine, TranscriptResult

STUB_TRANSCRIPT = "วัดความดันผู้ใหญ่"


class StubEngine(SttEngine):
    @property
    def model_name(self) -> str:
        return "stub"

    @property
    def warm(self) -> bool:
        return True  # nothing to load

    def load(self) -> None:
        return None

    def transcribe(self, wav_bytes: bytes) -> TranscriptResult:
        return TranscriptResult(text=STUB_TRANSCRIPT, language="th")
