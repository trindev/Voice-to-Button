"""Application settings, read from environment variables."""
from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

# backend/intents.yaml next to the `app` package; resolves to /app/intents.yaml
# in the container (where docker-compose bind-mounts the live registry).
_DEFAULT_INTENTS_PATH = Path(__file__).resolve().parent.parent / "intents.yaml"


@dataclass(frozen=True)
class Settings:
    stt_engine: str  # "whisper" | "stub"
    whisper_model: str  # "small" | "medium" | path such as /models/thonburian-small-ct2
    intents_path: str


def get_settings() -> Settings:
    return Settings(
        stt_engine=os.environ.get("STT_ENGINE", "whisper").strip().lower(),
        whisper_model=os.environ.get("WHISPER_MODEL", "small").strip(),
        intents_path=os.environ.get("INTENTS_PATH", str(_DEFAULT_INTENTS_PATH)),
    )
