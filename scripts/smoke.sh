#!/usr/bin/env bash
# Smoke test for voice-api (Patient Monitor command set).
#
# 1. Wait for /v1/healthz to report warm=true.
# 2. POST /v1/command/text "วัดความดันผู้ใหญ่" -> expect intent=START_BP_ADULT.
# 3. Generate a synthetic WAV fixture and POST /v1/command -> expect HTTP 200
#    with a schema-valid body (and intent=START_BP_ADULT in stub mode, because
#    the stub engine always transcribes the canned adult-BP command).
#
# Env: BASE_URL (default http://localhost:8000), SMOKE_TIMEOUT_S (default 180).
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8000}"
SMOKE_TIMEOUT_S="${SMOKE_TIMEOUT_S:-180}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "==> waiting for ${BASE_URL}/v1/healthz to be warm (timeout ${SMOKE_TIMEOUT_S}s)"
deadline=$(( $(date +%s) + SMOKE_TIMEOUT_S ))
engine=""
while true; do
  if body="$(curl -fsS "${BASE_URL}/v1/healthz" 2>/dev/null)"; then
    warm="$(printf '%s' "$body" | python3 -c 'import json,sys; print(str(json.load(sys.stdin).get("warm")).lower())')"
    engine="$(printf '%s' "$body" | python3 -c 'import json,sys; print(json.load(sys.stdin).get("engine", ""))')"
    if [ "$warm" = "true" ]; then
      echo "    healthz OK (engine=${engine})"
      break
    fi
    echo "    warm=false (model loading), retrying..."
  fi
  if [ "$(date +%s)" -ge "$deadline" ]; then
    echo "ERROR: backend never became warm within ${SMOKE_TIMEOUT_S}s" >&2
    exit 1
  fi
  sleep 2
done

echo "==> POST /v1/command/text {\"text\":\"วัดความดันผู้ใหญ่\"}"
response="$(curl -fsS -X POST "${BASE_URL}/v1/command/text" \
  -H 'Content-Type: application/json' \
  -d '{"text":"วัดความดันผู้ใหญ่"}')"
printf '%s' "$response" | python3 -c '
import json, sys, uuid
d = json.load(sys.stdin)
uuid.UUID(d["request_id"])
assert d["intent"] == "START_BP_ADULT", "expected START_BP_ADULT, got %s" % d["intent"]
expected_action = {"type": "PRESS", "target": "start_bp_adult", "confirm": False}
assert d["action"] == expected_action, d["action"]
assert d["timings_ms"]["stt"] == 0, d["timings_ms"]
print("    text command OK: intent=%s confidence=%s" % (d["intent"], d["confidence"]))
'

echo "==> generating WAV fixture"
python3 "${SCRIPT_DIR}/make_fixture.py" >/dev/null
FIXTURE="${SCRIPT_DIR}/fixtures/tone.wav"

echo "==> POST /v1/command (audio=${FIXTURE})"
response="$(curl -fsS -X POST "${BASE_URL}/v1/command" \
  -F "audio=@${FIXTURE};type=audio/wav")"
printf '%s' "$response" | SMOKE_ENGINE="$engine" python3 -c '
import json, os, sys, uuid
d = json.load(sys.stdin)
uuid.UUID(d["request_id"])
for key in ("transcript", "intent", "action", "confidence", "timings_ms"):
    assert key in d, "missing field: %s" % key
assert set(d["action"].keys()) == {"type", "target", "confirm"}, d["action"]
assert d["action"]["type"] in ("PRESS", "TOGGLE", "NONE"), d["action"]
assert isinstance(d["action"]["confirm"], bool), d["action"]
for key in ("stt", "intent", "total"):
    assert isinstance(d["timings_ms"][key], int), d["timings_ms"]
if os.environ.get("SMOKE_ENGINE") == "stub":
    assert d["intent"] == "START_BP_ADULT", "stub mode expected START_BP_ADULT, got %s" % d["intent"]
print("    audio command OK: intent=%s stt=%sms total=%sms" % (
    d["intent"], d["timings_ms"]["stt"], d["timings_ms"]["total"]))
'

echo "SMOKE OK"
