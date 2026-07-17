#!/usr/bin/env bash
# Record N seconds of Thai speech from the Mac microphone and send it through
# the real /v1/command pipeline — the fastest way to test pronunciation and
# tune intents.yaml phrases without an Android device.
#
# Usage:   scripts/mic-test.sh [seconds] [base_url]
# Example: scripts/mic-test.sh 4
# Needs:   brew install sox   (and the backend running: make up)
set -euo pipefail

SECONDS_TO_RECORD="${1:-4}"
BASE_URL="${2:-http://localhost:8000}"
TMP_WAV="$(mktemp /tmp/mic-test-XXXXXX).wav"
trap 'rm -f "$TMP_WAV" "${TMP_WAV%.wav}"' EXIT

if ! command -v rec >/dev/null 2>&1; then
  echo "ต้องติดตั้ง sox ก่อน: brew install sox" >&2
  exit 1
fi

if ! curl -sf "$BASE_URL/v1/healthz" | grep -q '"warm": *true'; then
  echo "backend ยังไม่พร้อม — รัน make up แล้วรอ warm=true ก่อน ($BASE_URL/v1/healthz)" >&2
  exit 1
fi

echo "🎙  พูดได้เลย! กำลังอัด ${SECONDS_TO_RECORD} วินาที... (เช่น \"วัดความดันผู้ใหญ่\")"
# The input device may force 48kHz; sox resamples to the 16kHz mono PCM16 the
# backend requires.
rec -q -c 1 -b 16 "$TMP_WAV" rate 16000 trim 0 "$SECONDS_TO_RECORD"

echo "⏳ ส่งเข้า $BASE_URL/v1/command ..."
curl -s -X POST "$BASE_URL/v1/command" \
  -F "audio=@$TMP_WAV;type=audio/wav" | python3 -c '
import json, sys
d = json.load(sys.stdin)
if "error" in d:
    print(f"❌ {d[\"error\"][\"code\"]}: {d[\"error\"][\"message\"]}"); sys.exit(1)
print(f"ได้ยินว่า : {d[\"transcript\"]!r}")
print(f"intent   : {d[\"intent\"]}  (confidence {d[\"confidence\"]:.2f})")
print(f"action   : {d[\"action\"]}")
print(f"เวลา     : stt {d[\"timings_ms\"][\"stt\"]} ms / รวม {d[\"timings_ms\"][\"total\"]} ms")
if d["intent"] == "UNKNOWN":
    print("→ UNKNOWN: ดูบรรทัด \"ได้ยินว่า\" — ถ้าถอดเพี้ยน เพิ่มคำนั้นเป็น synonym ใน backend/intents.yaml ได้เลย (hot-reload)")
'
