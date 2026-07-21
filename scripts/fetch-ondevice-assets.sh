#!/usr/bin/env bash
# Fetch the large binaries the on-device Android flavor needs but that are NOT
# committed to git (native AAR + whisper model weights — the no-weights rule):
#   - sherpa-onnx AAR  -> android/app/libs/
#   - whisper model    -> android/app/src/onDevice/assets/whisper/
#
# Run once before building the onDevice flavor:
#   scripts/fetch-ondevice-assets.sh
#   cd android && ./gradlew assembleOnDeviceDebug
#
# Idempotent: existing files are left in place. Default model is "small"
# (usable Thai, ~450MB APK); set MODEL=base for a smaller/weaker build.
# Keep MODEL in sync with SherpaStt.MODEL_PREFIX.
set -euo pipefail

SHERPA_VER="${SHERPA_VER:-1.13.4}"
MODEL="${MODEL:-small}"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIBS="$ROOT/android/app/libs"
ASSETS="$ROOT/android/app/src/onDevice/assets/whisper"
AAR_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v${SHERPA_VER}/sherpa-onnx-${SHERPA_VER}.aar"
MODEL_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-${MODEL}.tar.bz2"

mkdir -p "$LIBS" "$ASSETS"

# --- 1) native AAR ---------------------------------------------------------
AAR="$LIBS/sherpa-onnx-${SHERPA_VER}.aar"
if [ -f "$AAR" ]; then
  echo "✓ AAR already present: $AAR"
else
  echo "⇣ downloading sherpa-onnx AAR v${SHERPA_VER}..."
  curl -fSL -o "$AAR" "$AAR_URL"
fi

# --- 2) whisper model (int8 encoder/decoder + tokens) ----------------------
if [ -f "$ASSETS/${MODEL}-decoder.int8.onnx" ]; then
  echo "✓ model already present: $ASSETS/${MODEL}-*.int8.onnx"
else
  echo "⇣ downloading whisper-${MODEL} model (this is large)..."
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  curl -fSL -o "$tmp/model.tar.bz2" "$MODEL_URL"
  tar xjf "$tmp/model.tar.bz2" -C "$tmp"
  src="$tmp/sherpa-onnx-whisper-${MODEL}"
  # Keep only the int8 files the app loads (drop the fp32 duplicates).
  cp "$src/${MODEL}-encoder.int8.onnx" "$ASSETS/"
  cp "$src/${MODEL}-decoder.int8.onnx" "$ASSETS/"
  cp "$src/${MODEL}-tokens.txt" "$ASSETS/"
fi

echo ""
echo "on-device assets ready:"
du -h "$AAR" "$ASSETS"/* 2>/dev/null | sed 's/^/  /'
