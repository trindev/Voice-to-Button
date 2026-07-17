#!/usr/bin/env python3
"""Convert a Hugging Face Whisper checkpoint to CTranslate2 (int8) for
faster-whisper.

Default: biodatlab/whisper-th-small-combined -> /models/thonburian-small-ct2

Run inside a throwaway container (see scripts/README.md) so torch/transformers
never enter the runtime image or its requirements.txt.
"""
from __future__ import annotations

import argparse
import sys

DEFAULT_MODEL = "biodatlab/whisper-th-small-combined"
DEFAULT_OUTPUT = "/models/thonburian-small-ct2"
DEFAULT_QUANTIZATION = "int8"

# Files faster-whisper needs next to model.bin. Some checkpoints do not ship
# tokenizer.json; we retry with a reduced list and warn.
PREFERRED_COPY_FILES = ["tokenizer.json", "preprocessor_config.json"]
FALLBACK_COPY_FILES = ["preprocessor_config.json"]


def convert(model: str, output: str, quantization: str, force: bool) -> str:
    from ctranslate2.converters import TransformersConverter

    last_error: Exception | None = None
    for copy_files in (PREFERRED_COPY_FILES, FALLBACK_COPY_FILES):
        try:
            converter = TransformersConverter(model, copy_files=copy_files)
            output_dir = converter.convert(
                output, quantization=quantization, force=force
            )
            if "tokenizer.json" not in copy_files:
                print(
                    "WARNING: tokenizer.json was not copied from the checkpoint. "
                    "faster-whisper may fall back to its bundled tokenizer; "
                    "verify transcription quality.",
                    file=sys.stderr,
                )
            return str(output_dir)
        except Exception as error:  # missing optional files, etc.
            last_error = error
    raise SystemExit(f"conversion failed: {last_error}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", default=DEFAULT_MODEL, help="HF model id or path")
    parser.add_argument("--output", default=DEFAULT_OUTPUT, help="output directory")
    parser.add_argument(
        "--quantization", default=DEFAULT_QUANTIZATION, help="e.g. int8, int8_float16"
    )
    parser.add_argument(
        "--force", action="store_true", help="overwrite an existing output directory"
    )
    args = parser.parse_args()

    print(f"converting {args.model} -> {args.output} ({args.quantization}) ...")
    output_dir = convert(args.model, args.output, args.quantization, args.force)
    print(f"done: {output_dir}")
    print("point the backend at it with WHISPER_MODEL=" + args.output)


if __name__ == "__main__":
    main()
