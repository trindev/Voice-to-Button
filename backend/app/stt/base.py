"""STT engine interface (clean seam: swappable for a dedicated service later)."""
from __future__ import annotations

from abc import ABC, abstractmethod
from dataclasses import dataclass


@dataclass(frozen=True)
class TranscriptResult:
    text: str
    language: str = "th"


class SttEngine(ABC):
    """Speech-to-text engine contract used by the API layer."""

    @property
    @abstractmethod
    def model_name(self) -> str:
        """Human-readable model identifier reported by /v1/healthz."""

    @property
    @abstractmethod
    def warm(self) -> bool:
        """True once the engine is ready to serve transcriptions."""

    @abstractmethod
    def load(self) -> None:
        """Load model weights. May be slow; called from a background thread."""

    @abstractmethod
    def transcribe(self, wav_bytes: bytes) -> TranscriptResult:
        """Transcribe a WAV payload (16 kHz mono PCM16 expected)."""
