#!/usr/bin/env python3
"""Generate a synthetic WAV fixture: 440 Hz sine, 16 kHz mono PCM16, 2 s.

Output: scripts/fixtures/tone.wav (stdlib only — no dependencies).
Real recorded Thai utterances replace/augment this in Sprint 2.
"""
from __future__ import annotations

import math
import wave
from pathlib import Path

SAMPLE_RATE = 16000
DURATION_S = 2.0
FREQUENCY_HZ = 440.0
AMPLITUDE = 12000

OUTPUT = Path(__file__).resolve().parent / "fixtures" / "tone.wav"


def main() -> None:
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    frame_count = int(SAMPLE_RATE * DURATION_S)
    frames = bytearray()
    for i in range(frame_count):
        value = int(AMPLITUDE * math.sin(2 * math.pi * FREQUENCY_HZ * i / SAMPLE_RATE))
        frames += value.to_bytes(2, "little", signed=True)
    with wave.open(str(OUTPUT), "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)  # PCM16
        wav.setframerate(SAMPLE_RATE)
        wav.writeframes(bytes(frames))
    print(OUTPUT)


if __name__ == "__main__":
    main()
