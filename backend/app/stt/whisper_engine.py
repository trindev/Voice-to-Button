"""faster-whisper (CTranslate2) engine, CPU int8.

faster_whisper is imported lazily inside load() so that stub mode and unit
tests never pay the import/model cost.
"""
from __future__ import annotations

import io
import logging
import threading

from .base import SttEngine, TranscriptResult

logger = logging.getLogger("voice_api.stt")

# Decode params fixed by the decision record.
LANGUAGE = "th"
BEAM_SIZE = 1
VAD_FILTER = True
CONDITION_ON_PREVIOUS_TEXT = False
INITIAL_PROMPT = (
    "วัดความดันผู้ใหญ่ ผู้ใหญ่ตัวใหญ่ วัยรุ่น ทารก ขนาดคัฟ "
    "เปิดอีเคจี ปิดอีเคจี อาร์อาร์ โอทูเอส ปิดเครื่อง"
)

# Anti-hallucination segment gate (never-guess-press).
#
# On noisy/garbled audio whisper hallucinates text — and because
# INITIAL_PROMPT contains the command phrases, it hallucinates *commands*
# (observed live 2026-07-17: garbled speech -> "โอทูเอส ปิดเครื่อง" ->
# POWER_OFF confidence 1.0). A wrong transcript is far more dangerous than
# a dropped one, so segments the model itself flags as unreliable are
# discarded (classic Whisper heuristic: probably-no-speech AND low mean
# token logprob), and consecutive duplicate segments (a common
# hallucination loop signature, e.g. "วัดความดันทารุ วัดความดันทารุ") are
# collapsed to one.
NO_SPEECH_PROB_MAX = 0.6
AVG_LOGPROB_MIN = -1.0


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
        return TranscriptResult(
            text=filter_segments(segments), language=LANGUAGE
        )


def filter_segments(segments) -> str:
    """Join whisper segments while dropping likely hallucinations.

    Each segment needs .text, .no_speech_prob and .avg_logprob (duck-typed
    so unit tests do not require faster_whisper).
    """
    kept: list[str] = []
    for segment in segments:
        if (
            segment.no_speech_prob > NO_SPEECH_PROB_MAX
            and segment.avg_logprob < AVG_LOGPROB_MIN
        ):
            logger.info(
                "dropped unreliable segment %r (no_speech_prob=%.2f, "
                "avg_logprob=%.2f)",
                segment.text,
                segment.no_speech_prob,
                segment.avg_logprob,
            )
            continue
        text = segment.text.strip()
        if text and kept and kept[-1] == text:
            logger.info("collapsed repeated segment %r", text)
            continue
        if text:
            kept.append(text)
    return " ".join(kept)
