"""faster-whisper (CTranslate2) engine, CPU int8.

faster_whisper is imported lazily inside load() so that stub mode and unit
tests never pay the import/model cost.
"""
from __future__ import annotations

import io
import threading

from .base import SttEngine, TranscriptResult

# Decode params fixed by the decision record.
LANGUAGE = "th"
BEAM_SIZE = 1
VAD_FILTER = True
CONDITION_ON_PREVIOUS_TEXT = False
INITIAL_PROMPT = (
    "วัดความดันผู้ใหญ่ ผู้ใหญ่ตัวใหญ่ วัยรุ่น ทารก ขนาดคัฟ "
    "เปิดอีเคจี ปิดอีเคจี อาร์อาร์ โอทูเอส ปิดเครื่อง"
)


class WhisperEngine(SttEngine):
    def __init__(self, model_name: str) -> None:
        self._model_name = model_name
        self._model = None
        self._load_lock = threading.Lock()

    @property
    def model_name(self) -> str:
        return self._model_name

    @property
    def warm(self) -> bool:
        return self._model is not None

    def load(self) -> None:
        """Download (if needed) and load model weights. Idempotent."""
        with self._load_lock:
            if self._model is not None:
                return
            from faster_whisper import WhisperModel  # lazy: heavy import

            self._model = WhisperModel(
                self._model_name, device="cpu", compute_type="int8"
            )

    def transcribe(self, wav_bytes: bytes) -> TranscriptResult:
        if self._model is None:
            raise RuntimeError("whisper model not loaded yet (warm=false)")
        # faster-whisper accepts a BinaryIO directly.
        segments, _info = self._model.transcribe(
            io.BytesIO(wav_bytes),
            language=LANGUAGE,
            beam_size=BEAM_SIZE,
            vad_filter=VAD_FILTER,
            condition_on_previous_text=CONDITION_ON_PREVIOUS_TEXT,
            initial_prompt=INITIAL_PROMPT,
        )
        text = "".join(segment.text for segment in segments).strip()
        return TranscriptResult(text=text, language=LANGUAGE)
