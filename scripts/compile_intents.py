#!/usr/bin/env python3
"""Compile backend/intents.yaml into a flat JSON the on-device Kotlin matcher
can load from assets.

It reuses the REAL backend matcher (app.intent.matcher) so the normalized
phrases and the gated / extendable-stem flags are computed with the exact
same pipeline (pythainlp normalize + newmm tokenize) as production. The
on-device matcher then only has to normalize the runtime input and run the
same exact/guard/fuzzy logic — no Thai tokenizer needed on the device.

Usage (from repo root, with backend deps available — e.g. a venv that has
pythainlp/rapidfuzz/pyyaml installed):

    PYTHONPATH=backend python scripts/compile_intents.py \
        > android/app/src/onDevice/assets/intents_compiled.json
"""
from __future__ import annotations

import json
import os
import sys

# Import the real matcher so compile-time normalization == runtime backend.
from app.intent.matcher import (  # noqa: E402
    DEFAULT_FUZZY_THRESHOLD,
    GATED_THRESHOLD_BONUS,
    MAX_GATED_PHRASE_CHARS,
    PARTICLES,
    IntentMatcher,
)

INTENTS_PATH = os.environ.get(
    "INTENTS_PATH",
    os.path.join(os.path.dirname(__file__), "..", "backend", "intents.yaml"),
)


def main() -> None:
    matcher = IntentMatcher(INTENTS_PATH)
    intents = []
    for intent in matcher._intents:  # noqa: SLF001 — deliberate reuse
        intents.append(
            {
                "id": intent.id,
                "action": {
                    "type": intent.action["type"],
                    "target": intent.action["target"],
                    "confirm": bool(intent.action["confirm"]),
                },
                "phrases": [
                    {
                        "text": p.text,
                        "gated": bool(p.gated),
                        "extendable": bool(p.extendable),
                    }
                    for p in intent.phrases
                ],
            }
        )

    payload = {
        # Kept in sync with app.intent.matcher constants at compile time.
        "fuzzy_threshold": matcher._threshold,  # noqa: SLF001
        "gated_bonus": GATED_THRESHOLD_BONUS,
        "max_gated_phrase_chars": MAX_GATED_PHRASE_CHARS,
        "default_fuzzy_threshold": DEFAULT_FUZZY_THRESHOLD,
        # The Kotlin normalizer strips these as trailing tokens.
        "particles": sorted(PARTICLES),
        "intents": intents,
    }
    json.dump(payload, sys.stdout, ensure_ascii=False, indent=2)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
