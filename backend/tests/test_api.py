"""API tests with TestClient in stub STT mode (no model download needed).

Covers the v1 contract: success schema (action always carries confirm),
error shape {"error": {"code", "message"}} on every error path, WAV
validation (16 kHz mono PCM16, <=10 s) and MODEL_NOT_READY.
"""
from __future__ import annotations

import io
import math
import os
import uuid
import wave

# Must be set before app.main reads settings during lifespan startup.
os.environ["STT_ENGINE"] = "stub"

import pytest
from fastapi.testclient import TestClient

from app.main import app


@pytest.fixture(scope="module")
def client():
    # Context manager runs the lifespan (engine + matcher initialization).
    with TestClient(app) as test_client:
        yield test_client


def make_wav_bytes(
    duration_s: float = 0.5,
    sample_rate: int = 16000,
    channels: int = 1,
    sample_width: int = 2,
) -> bytes:
    """Build a PCM sine WAV entirely in memory (defaults match the contract)."""
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as wav:
        wav.setnchannels(channels)
        wav.setsampwidth(sample_width)
        wav.setframerate(sample_rate)
        frames = bytearray()
        for i in range(int(sample_rate * duration_s)):
            value = int(12000 * math.sin(2 * math.pi * 440.0 * i / sample_rate))
            sample = value.to_bytes(2, "little", signed=True)[:sample_width]
            frames += sample * channels
        wav.writeframes(bytes(frames))
    return buffer.getvalue()


def assert_command_schema(body: dict) -> None:
    uuid.UUID(body["request_id"])  # raises if not a valid uuid
    assert isinstance(body["transcript"], str)
    assert isinstance(body["intent"], str)
    assert set(body["action"].keys()) == {"type", "target", "confirm"}
    assert body["action"]["type"] in {"PRESS", "TOGGLE", "NONE"}
    assert isinstance(body["action"]["confirm"], bool)
    assert isinstance(body["confidence"], (int, float))
    timings = body["timings_ms"]
    for key in ("stt", "intent", "total"):
        assert isinstance(timings[key], int)
        assert timings[key] >= 0


def assert_error_shape(body: dict, code: str) -> None:
    assert set(body.keys()) == {"error"}
    assert body["error"]["code"] == code
    assert isinstance(body["error"]["message"], str)
    assert body["error"]["message"]


# --- healthz -----------------------------------------------------------------


def test_healthz(client: TestClient) -> None:
    response = client.get("/v1/healthz")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["engine"] == "stub"
    assert body["model"] == "stub"  # stub mode reports model "stub"
    assert body["warm"] is True


# --- /v1/command/text ----------------------------------------------------------

TEXT_CASES = [
    (
        "วัดความดันผู้ใหญ่",
        "START_BP_ADULT",
        {"type": "PRESS", "target": "start_bp_adult", "confirm": False},
    ),
    (
        "ช่วยวัดความดันทารกหน่อยครับ",
        "START_BP_INFANT",
        {"type": "PRESS", "target": "start_bp_infant", "confirm": False},
    ),
    (
        "เปิดอีเคจี",
        "TOGGLE_EKG",
        {"type": "TOGGLE", "target": "ekg", "confirm": False},
    ),
    (
        "ปิดเครื่อง",
        "POWER_OFF",
        {"type": "PRESS", "target": "power_off", "confirm": True},
    ),
    (
        "วัดความดันเด็ก",  # ambiguous Teen/Infant -> never guess
        "UNKNOWN",
        {"type": "NONE", "target": None, "confirm": False},
    ),
    (
        "สวัสดีตอนเช้า",
        "UNKNOWN",
        {"type": "NONE", "target": None, "confirm": False},
    ),
]


@pytest.mark.parametrize("text,intent,action", TEXT_CASES)
def test_command_text(client: TestClient, text: str, intent: str, action: dict) -> None:
    response = client.post("/v1/command/text", json={"text": text})
    assert response.status_code == 200
    body = response.json()
    assert_command_schema(body)
    assert body["transcript"] == text
    assert body["intent"] == intent
    assert body["action"] == action
    assert body["timings_ms"]["stt"] == 0  # contract: no STT on the text path


def test_command_text_missing_field_is_400_invalid_text(client: TestClient) -> None:
    response = client.post("/v1/command/text", json={"speech": "วัดความดัน"})
    assert response.status_code == 400
    assert_error_shape(response.json(), "INVALID_TEXT")


@pytest.mark.parametrize("text", ["", "   ", "\n\t "])
def test_command_text_empty_is_400_invalid_text(client: TestClient, text: str) -> None:
    response = client.post("/v1/command/text", json={"text": text})
    assert response.status_code == 400
    assert_error_shape(response.json(), "INVALID_TEXT")


# --- /v1/command (audio) --------------------------------------------------------


def test_command_audio_stub(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("utterance.wav", make_wav_bytes(), "audio/wav")},
    )
    assert response.status_code == 200
    body = response.json()
    assert_command_schema(body)
    # Stub engine always transcribes the canned adult-BP command.
    assert body["transcript"] == "วัดความดันผู้ใหญ่"
    assert body["intent"] == "START_BP_ADULT"
    assert body["action"] == {
        "type": "PRESS",
        "target": "start_bp_adult",
        "confirm": False,
    }


def test_command_missing_audio_field_is_400(client: TestClient) -> None:
    response = client.post(
        "/v1/command", files={"sound": ("x.wav", make_wav_bytes(), "audio/wav")}
    )
    assert response.status_code == 400
    assert_error_shape(response.json(), "MISSING_AUDIO_FIELD")


def test_command_audio_not_wav_is_400(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("garbage.bin", b"definitely not a wav file", "audio/wav")},
    )
    assert response.status_code == 400
    assert_error_shape(response.json(), "INVALID_AUDIO")


def test_command_audio_truncated_wav_is_400(client: TestClient) -> None:
    corrupted = make_wav_bytes()[:20]  # header cut mid-way
    response = client.post(
        "/v1/command", files={"audio": ("broken.wav", corrupted, "audio/wav")}
    )
    assert response.status_code == 400
    assert_error_shape(response.json(), "INVALID_AUDIO")


def test_command_audio_wrong_sample_rate_is_400(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("8k.wav", make_wav_bytes(sample_rate=8000), "audio/wav")},
    )
    assert response.status_code == 400
    body = response.json()
    assert_error_shape(body, "INVALID_AUDIO")
    assert "16000" in body["error"]["message"]


def test_command_audio_stereo_is_400(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("stereo.wav", make_wav_bytes(channels=2), "audio/wav")},
    )
    assert response.status_code == 400
    body = response.json()
    assert_error_shape(body, "INVALID_AUDIO")
    assert "mono" in body["error"]["message"]


def test_command_audio_not_pcm16_is_400(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("8bit.wav", make_wav_bytes(sample_width=1), "audio/wav")},
    )
    assert response.status_code == 400
    body = response.json()
    assert_error_shape(body, "INVALID_AUDIO")
    assert "PCM16" in body["error"]["message"]


def test_command_audio_too_long_is_400(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("long.wav", make_wav_bytes(duration_s=10.5), "audio/wav")},
    )
    assert response.status_code == 400
    body = response.json()
    assert_error_shape(body, "INVALID_AUDIO")
    assert "too long" in body["error"]["message"]


def test_command_audio_exactly_10s_is_accepted(client: TestClient) -> None:
    response = client.post(
        "/v1/command",
        files={"audio": ("max.wav", make_wav_bytes(duration_s=10.0), "audio/wav")},
    )
    assert response.status_code == 200


# --- MODEL_NOT_READY -----------------------------------------------------------


class _ColdEngine:
    """Engine double reporting warm=False (stub is always warm)."""

    model_name = "cold"
    warm = False


def test_command_audio_model_not_ready_is_503(client: TestClient) -> None:
    real_engine = client.app.state.engine
    client.app.state.engine = _ColdEngine()
    try:
        response = client.post(
            "/v1/command",
            files={"audio": ("utterance.wav", make_wav_bytes(), "audio/wav")},
        )
        assert response.status_code == 503
        assert_error_shape(response.json(), "MODEL_NOT_READY")
    finally:
        client.app.state.engine = real_engine
