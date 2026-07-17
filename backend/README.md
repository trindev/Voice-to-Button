# voice-api (backend)

Backend ของ Voice-to-Button MVP: รับเสียงพูดภาษาไทย → ถอดเสียง (STT ด้วย faster-whisper บน CPU)
→ จับเจตนา (rule-based intent matcher) → ส่ง action กลับให้แอพ Android ไปกดปุ่ม

หลักการสำคัญ: **never guess-press** — ถ้าคะแนน match ต่ำกว่า threshold ตอบ `UNKNOWN`
(`action = {"type":"NONE","target":null}`) ห้ามเดาแล้วกดผิดปุ่ม

```mermaid
flowchart LR
    A[Android app\nPush-to-talk WAV] -->|POST /v1/command| B[FastAPI voice-api :8000]
    B --> C[SttEngine\nwhisper หรือ stub]
    C -->|transcript| D[IntentMatcher\nintents.yaml + hot reload]
    D -->|intent + action + confidence| A
```

## วิธีรัน

ต้องมี Docker (OrbStack บน Apple Silicon ใช้ได้ — image เป็น arm64-compatible) แล้วสั่งจาก root ของ repo:

```sh
make up        # ของจริง: STT_ENGINE=whisper (ครั้งแรกจะดาวน์โหลดโมเดลลง volume `models` — รอ warm=true)
make up-stub   # walking skeleton / CI: STT ตอบ "วัดความดันผู้ใหญ่" เสมอ, warm ทันที
make logs      # ดู log — มี per-command INFO log (logger voice_api.command) โชว์ transcript/intent/confidence ต่อ request
make test      # pytest ใน container (stub mode — เร็ว ไม่โหลดโมเดล)
make smoke     # smoke test end-to-end กับ backend ที่รันอยู่
make bench     # วัด latency ต่อ fixture (Sprint 2 ใช้ตัดสิน model)
make eval      # intent accuracy ต่อ corpus (corpus มาใน Sprint 2 — ตอนนี้พิมพ์คำอธิบาย + ทดสอบ text path)
make demo      # go/no-go: up + รอ healthz warm + golden smoke
make down      # ปิด
```

เช็คสถานะเร็วๆ: `curl http://localhost:8000/v1/healthz`

ทดสอบด้วยเสียงจริงโดยไม่ต้องใช้แอพ Android: `scripts/mic-test.sh [วินาที]` — อัดเสียงจากไมค์ Mac
แล้วยิงเข้า `POST /v1/command` ของ backend ที่รันอยู่ (ต้อง `brew install sox` ก่อน — ดู `scripts/README.md`)

## Environment variables

| ตัวแปร | ค่า default | ความหมาย |
|---|---|---|
| `STT_ENGINE` | `whisper` | `whisper` = faster-whisper จริง, `stub` = ตอบ transcript คงที่ "วัดความดันผู้ใหญ่" (เทสต์/CI) |
| `WHISPER_MODEL` | `small` | `small` (= Systran/faster-whisper-small โหลดอัตโนมัติ), path เช่น `/models/thonburian-small-ct2` (ดู `scripts/README.md`), หรือ `medium` = accuracy mode (ต้องการ RAM ~6GB — เกิน `mem_limit: 4g` ใน compose ต้องปรับเอง) |
| `HF_HOME` | `/models` | cache ของ Hugging Face — ชี้ลง named volume `models` เพื่อไม่โหลดซ้ำและไม่หลุดเข้า git |
| `INTENTS_PATH` | `/app/intents.yaml` | (ทางเลือก) path ของ command registry |

Decode params ของ whisper เป็นค่าคงที่ในโค้ด (`app/stt/whisper_engine.py`):
`language="th"`, `beam_size=1`, `vad_filter=True`, `condition_on_previous_text=False`,
`initial_prompt="วัดความดันผู้ใหญ่ ผู้ใหญ่ตัวใหญ่ วัยรุ่น ทารก ขนาดคัฟ เปิดอีเคจี ปิดอีเคจี อาร์อาร์ โอทูเอส ปิดเครื่อง"`

หลัง decode มี **anti-hallucination segment gate** (`whisper_engine.filter_segments`):
ทิ้ง segment ที่ `no_speech_prob > 0.6` และ `avg_logprob < -1.0` และยุบ segment ที่ซ้ำติดกัน
ก่อนส่ง transcript เข้า matcher — กันเสียงเงียบ/noise กลายเป็นข้อความหลอน (ดู ADR-0002 addendum)

## API (v1)

| Endpoint | คำอธิบาย |
|---|---|
| `GET /v1/healthz` | `{"status":"ok","engine":"whisper","model":"small","warm":true}` — ระหว่างโหลดโมเดลตอบ `warm:false` ด้วย HTTP 200 (compose healthcheck ถือว่า healthy เมื่อ `warm=true`) |
| `POST /v1/command` | multipart/form-data field `audio` = WAV 16kHz mono PCM16 → `{"request_id","transcript","intent","action":{"type","target","confirm"},"confidence","timings_ms":{"stt","intent","total"}}` — 400 ถ้าไฟล์อ่านไม่ได้/ไม่มี field, 503 ถ้าโมเดลยังไม่ warm |
| `POST /v1/command/text` | JSON `{"text":"..."}` → เหมือนข้างบนแต่ `transcript` = input และ `timings_ms.stt = 0` — ไว้จูน intent โดยไม่ต้องมีเสียง (QA ใช้ตัวนี้) |

`intent=UNKNOWN` → `action={"type":"NONE","target":null}` และ `confidence` = คะแนน match
ที่ดีที่สุดที่ยังต่ำกว่า threshold

## โครงสร้าง

```
backend/
├── Dockerfile
├── requirements.txt
├── intents.yaml          # command registry (bind-mount + hot-reload)
├── app/
│   ├── main.py           # FastAPI endpoints + lifespan (โหลดโมเดลใน background thread)
│   ├── config.py         # อ่าน env
│   ├── stt/
│   │   ├── base.py       # SttEngine interface + TranscriptResult
│   │   ├── whisper_engine.py  # faster-whisper CT2 int8 (import แบบ lazy)
│   │   └── stub_engine.py     # ตอบ "วัดความดันผู้ใหญ่" เสมอ (ห้าม import faster_whisper)
│   └── intent/
│       └── matcher.py    # normalize → strip particles → newmm → exact → fuzzy → UNKNOWN
└── tests/
    ├── test_intent.py    # ตารางเคส matcher
    ├── test_api.py       # TestClient ใน stub mode
    └── test_stt_filter.py # เคสของ filter_segments (STT anti-hallucination gate)
```

## Intent matcher ทำงานอย่างไร

1. `pythainlp.util.normalize` แก้อักขระเพี้ยน (เช่น `เเ` → `แ`)
2. ตัด polite particles: ครับ ค่ะ คะ นะ หน่อย ด้วย ที
3. tokenize ด้วย newmm แล้ว join กลับ (ตัดช่องว่าง)
4. **exact phrase containment** — phrase ปรากฏใน input → confidence 1.0
5. ไม่เจอ → **fuzzy fallback** ด้วย RapidFuzz `partial_ratio` เทียบ `fuzzy_threshold` (default 82)
   — input ที่สั้นกว่า phrase ใช้ `ratio` ทั้งประโยคแทน กัน fragment สั้นๆ ไป match มั่ว
6. ไม่ผ่าน threshold → `UNKNOWN`

**Single-token gating**: phrase ที่เป็น token เดี่ยวและสั้น (≤3 ตัวอักษร เช่น `ไฟ`)
จะไม่ถูกใช้เป็น exact match และต้องผ่าน fuzzy threshold ที่สูงกว่า (threshold + 10)
แบบเทียบทั้ง input — เพื่อรักษาหลัก never-guess-press

**Extendable-stem guard** (ADR-0003): phrase ที่เป็น prefix ของ phrase ที่ยาวกว่าใน intent อื่น
(เช่น `วัดความดัน` เป็น prefix ของ `วัดความดันผู้ใหญ่`) — ถ้า input มี residue ที่ระบบไม่รู้จัก
ต่อท้าย stem → ตอบ `UNKNOWN` ทันที; กติกาถ่ายทอดถึง phrase ที่ลงท้ายด้วย stem นั้นด้วย
และ fuzzy ของ phrase กลุ่มนี้ใช้ whole-input `ratio` ที่ threshold + 10 เช่นเดียวกับ single-token

## วิธีเพิ่ม intent / synonym

1. แก้ `backend/intents.yaml` (บนเครื่อง host — ไฟล์ถูก bind-mount เข้า container แบบ read-only):

   ```yaml
   - id: MY_NEW_INTENT
     action: {type: PRESS, target: my_button}
     phrases:
       - วลีหลัก
       - วลีพ้องความหมาย
   ```

2. เซฟไฟล์ — matcher เช็ค mtime ทุก request แล้ว **hot-reload อัตโนมัติ** ไม่ต้อง restart
3. ทดสอบทันทีด้วย text path:

   ```sh
   curl -X POST http://localhost:8000/v1/command/text \
     -H 'Content-Type: application/json' -d '{"text":"วลีหลัก"}'
   ```

กติกา: อย่าใส่คำโดดพยางค์เดียว/คำกว้าง (เช่น `วัด`, `ปิด`) เป็น phrase โดยหวังผล exact match —
matcher จะ gate ให้เองถ้าเผลอใส่ แต่ทางที่ดีคือใช้วลีที่เจาะจงพอ, อย่าใส่ particle ในวลี
(ระบบตัดออกจาก input อยู่แล้ว), แล้วเพิ่มเคสใน `tests/test_intent.py` + รัน `make test`

ระวังด้วยว่า phrase ที่เป็น prefix ของ phrase ใน intent อื่น (เช่น `วัดความดัน` ซึ่งเป็น prefix ของ
`วัดความดันผู้ใหญ่`) จะโดน extendable-stem guard (ADR-0003) — input ที่มี residue ไม่รู้จักต่อท้าย
จะตกเป็น `UNKNOWN` แทนที่จะ match phrase สั้น ซึ่งเป็นพฤติกรรมที่ตั้งใจตามหลัก never-guess-press

## โมเดล

- น้ำหนักโมเดลอยู่ใน named volume `models` (mount ที่ `/models`) — **ห้าม commit ลง git**
- แปลง Thai fine-tune (Thonburian) เป็น CT2: ดู `scripts/README.md`
- Sprint 2: `make bench` + `make eval` (gate ≥85% intent accuracy) เป็นตัวตัดสินว่าใช้โมเดลไหน
