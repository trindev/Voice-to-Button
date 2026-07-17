"""voice-api: FastAPI app implementing the v1 contract.

Endpoints:
- GET  /v1/healthz       -> status/engine/model/warm
- POST /v1/command       -> multipart WAV -> STT -> intent
- POST /v1/command/text  -> text -> intent (STT bypass, for QA tuning)

Every error path answers the contract error shape:
    {"error": {"code": "...", "message": "..."}}
with codes: MISSING_AUDIO_FIELD, INVALID_AUDIO, INVALID_TEXT, MODEL_NOT_READY.
"""
from __future__ import annotations

import io
import logging
import threading
import time
import uuid
import wave
from contextlib import asynccontextmanager

from fastapi import FastAPI, File, Request, UploadFile
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel
from starlette.exceptions import HTTPException as StarletteHTTPException

from .config import get_settings
from .intent.matcher import IntentMatcher, MatchResult
from .stt import create_engine

# Audio contract: 16 kHz mono PCM16 WAV, at most this many seconds.
REQUIRED_SAMPLE_RATE = 16_000
REQUIRED_CHANNELS = 1
REQUIRED_SAMPLE_WIDTH_BYTES = 2  # PCM16
MAX_AUDIO_SECONDS = 10.0


class ApiError(Exception):
    """Contract error: rendered as {"error": {"code", "message"}}."""

    def __init__(self, status_code: int, code: str, message: str) -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message


def _error_response(status_code: int, code: str, message: str) -> JSONResponse:
    return JSONResponse(
        status_code=status_code,
        content={"error": {"code": code, "message": message}},
    )


class TextCommand(BaseModel):
    text: str


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    engine = create_engine(settings)
    app.state.settings = settings
    app.state.engine = engine
    app.state.matcher = IntentMatcher(settings.intents_path)
    if not engine.warm:
        # Load weights in the background so /v1/healthz can answer
        # warm=false (HTTP 200) while the model is loading, per contract.
        threading.Thread(
            target=engine.load, name="stt-model-loader", daemon=True
        ).start()
    yield


app = FastAPI(title="voice-api", version="1.0.0", lifespan=lifespan)


@app.exception_handler(ApiError)
async def api_error_handler(request: Request, exc: ApiError) -> JSONResponse:
    return _error_response(exc.status_code, exc.code, exc.message)


@app.exception_handler(RequestValidationError)
async def validation_error_handler(
    request: Request, exc: RequestValidationError
) -> JSONResponse:
    # Contract: malformed requests answer 400 (not FastAPI's default 422)
    # with the error shape. Missing/invalid `text` on the text endpoint is
    # INVALID_TEXT; anything malformed on the audio endpoint means the
    # multipart `audio` field is missing/broken.
    if request.url.path.endswith("/command/text"):
        return _error_response(
            400,
            "INVALID_TEXT",
            'body must be JSON {"text": "..."} with a non-empty string',
        )
    return _error_response(
        400, "MISSING_AUDIO_FIELD", "multipart field 'audio' is required"
    )


@app.exception_handler(StarletteHTTPException)
async def http_exception_handler(
    request: Request, exc: StarletteHTTPException
) -> JSONResponse:
    # Fallback so even framework-raised errors (404, 405, ...) keep the shape.
    return _error_response(exc.status_code, f"HTTP_{exc.status_code}", str(exc.detail))


def _validate_wav(data: bytes) -> None:
    """Enforce the audio contract: readable WAV, 16 kHz mono PCM16, <= 10 s.

    Raises ApiError(400, INVALID_AUDIO) with a message saying what is wrong.
    """
    try:
        with wave.open(io.BytesIO(data)) as wav:
            channels = wav.getnchannels()
            sample_width = wav.getsampwidth()
            sample_rate = wav.getframerate()
            frame_count = wav.getnframes()
            compression = wav.getcomptype()
    except Exception:
        raise ApiError(
            400,
            "INVALID_AUDIO",
            "field 'audio' is not a readable WAV file "
            "(expected RIFF/WAVE, 16kHz mono PCM16, <=10s)",
        )
    if compression != "NONE" or sample_width != REQUIRED_SAMPLE_WIDTH_BYTES:
        raise ApiError(
            400,
            "INVALID_AUDIO",
            f"WAV must be PCM16 (got comptype={compression}, "
            f"sample_width={sample_width * 8}-bit)",
        )
    if channels != REQUIRED_CHANNELS:
        raise ApiError(
            400, "INVALID_AUDIO", f"WAV must be mono (got {channels} channels)"
        )
    if sample_rate != REQUIRED_SAMPLE_RATE:
        raise ApiError(
            400,
            "INVALID_AUDIO",
            f"WAV sample rate must be {REQUIRED_SAMPLE_RATE} Hz (got {sample_rate})",
        )
    if frame_count <= 0:
        raise ApiError(400, "INVALID_AUDIO", "WAV contains no audio frames")
    duration_s = frame_count / sample_rate
    if duration_s > MAX_AUDIO_SECONDS:
        raise ApiError(
            400,
            "INVALID_AUDIO",
            f"WAV is too long: {duration_s:.2f}s (max {MAX_AUDIO_SECONDS:.0f}s)",
        )


# Uvicorn only configures its own loggers; give app loggers a visible INFO
# handler so per-command lines reach `docker compose logs` / `make logs`.
logging.basicConfig(
    level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s"
)
logger = logging.getLogger("voice_api.command")


def _response(
    transcript: str, match: MatchResult, stt_ms: int, intent_ms: int, total_start: float
) -> dict:
    # One line per command so phrase tuning can see exactly what the STT
    # heard and what the matcher decided (docker compose logs / make logs).
    logger.info(
        "transcript=%r intent=%s confidence=%.2f matched_by=%s phrase=%r stt_ms=%d",
        transcript,
        match.intent,
        match.confidence,
        match.matched_by,
        match.matched_phrase,
        stt_ms,
    )
    return {
        "request_id": str(uuid.uuid4()),
        "transcript": transcript,
        "intent": match.intent,
        # Matcher-normalized action: {"type": PRESS|TOGGLE|NONE, "target",
        # "confirm"} — confirm is always present (default false).
        "action": match.action,
        "confidence": match.confidence,
        "timings_ms": {
            "stt": stt_ms,
            "intent": intent_ms,
            "total": int((time.perf_counter() - total_start) * 1000),
        },
    }


@app.get("/v1/healthz")
def healthz(request: Request) -> dict:
    settings = request.app.state.settings
    engine = request.app.state.engine
    return {
        "status": "ok",
        "engine": settings.stt_engine,
        "model": engine.model_name,  # stub mode reports "stub"
        "warm": engine.warm,
    }


@app.post("/v1/command")
def command_audio(
    request: Request, audio: UploadFile | None = File(default=None)
) -> dict:
    engine = request.app.state.engine
    matcher = request.app.state.matcher
    if not engine.warm:
        raise ApiError(
            503, "MODEL_NOT_READY", "STT model is still loading (warm=false)"
        )
    if audio is None:
        raise ApiError(
            400, "MISSING_AUDIO_FIELD", "missing multipart field 'audio'"
        )

    total_start = time.perf_counter()
    data = audio.file.read()
    _validate_wav(data)

    stt_start = time.perf_counter()
    transcript = engine.transcribe(data).text
    stt_ms = int((time.perf_counter() - stt_start) * 1000)

    intent_start = time.perf_counter()
    match = matcher.match(transcript)
    intent_ms = int((time.perf_counter() - intent_start) * 1000)

    return _response(transcript, match, stt_ms, intent_ms, total_start)


@app.post("/v1/command/text")
def command_text(request: Request, body: TextCommand) -> dict:
    # STT bypass for QA/intent tuning — works even while the model warms up.
    matcher = request.app.state.matcher
    if not body.text.strip():
        raise ApiError(
            400, "INVALID_TEXT", "field 'text' must not be empty or whitespace-only"
        )
    total_start = time.perf_counter()

    intent_start = time.perf_counter()
    match = matcher.match(body.text)
    intent_ms = int((time.perf_counter() - intent_start) * 1000)

    return _response(body.text, match, 0, intent_ms, total_start)
