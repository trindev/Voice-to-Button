# API Contract — Voice-to-Button MVP (v1)

> **Source of truth** ของ API ระหว่าง Android app ↔ `voice-api` backend
> ทุกฝ่าย (be, fe, qa, tester) ต้องยึดเอกสารนี้เป๊ะๆ — ชื่อ endpoint, field, ค่า enum ห้ามเพี้ยนแม้แต่ตัวเดียว
> เอกสารคู่กัน: [`docs/api/openapi.yaml`](api/openapi.yaml) (OpenAPI 3.1 — เป็นเอกสารอ้างอิง ไม่มี codegen, client เขียนมือ)

- **Base URL (dev):** `http://<host>:8000` (OrbStack publish port 8000 บน host / `adb reverse tcp:8000 tcp:8000` / emulator ใช้ `10.0.2.2:8000`)
- **Prefix:** ทุก endpoint อยู่ใต้ `/v1/`
- **Encoding:** response เป็น `application/json; charset=utf-8` เสมอ

---

## 1. ตาราง endpoint

| Method | Path | Request | Response (200) | ใช้ทำอะไร |
|---|---|---|---|---|
| GET | `/v1/healthz` | — | สถานะ engine/model/warm | health check (Android health chip poll ทุก 10s, compose healthcheck) |
| POST | `/v1/command` | `multipart/form-data` field `audio` = ไฟล์ WAV | ผล STT + intent + action | เส้นทางหลัก: เสียง → ปุ่ม |
| POST | `/v1/command/text` | `application/json` `{"text": "..."}` | เหมือน `/v1/command` แต่ข้าม STT | จูน/ทดสอบ intent โดยไม่ต้องมีเสียง (QA ใช้ตัวนี้) |

---

## 2. GET /v1/healthz

ตอบ **HTTP 200 เสมอ** ตราบใดที่ process ยังรับ request ได้ — สถานะความพร้อมดูจาก field `warm`

### Response 200 — พร้อมใช้งาน

```json
{
  "status": "ok",
  "engine": "whisper",
  "model": "small",
  "warm": true
}
```

### Response 200 — กำลังโหลดโมเดล (ยังไม่ warm)

```json
{
  "status": "ok",
  "engine": "whisper",
  "model": "small",
  "warm": false
}
```

| Field | Type | ความหมาย |
|---|---|---|
| `status` | string | `"ok"` เสมอเมื่อ process ตอบได้ |
| `engine` | string | STT engine ที่ active: `"whisper"` หรือ `"stub"` (ตาม env `STT_ENGINE`) |
| `model` | string | ชื่อ/path ของโมเดล เช่น `"small"`, `"medium"`, `"/models/thonburian-small-ct2"` (stub mode รายงาน `"stub"`) |
| `warm` | boolean | `true` = โมเดลโหลดเสร็จ พร้อมรับ `/v1/command`; `false` = กำลังโหลด (ยิง `/v1/command` จะได้ 503) |

หมายเหตุ: compose healthcheck ถือว่า container healthy เมื่อ `warm == true` เท่านั้น (start_period 120s เผื่อโหลดโมเดลครั้งแรก)

---

## 3. POST /v1/command

เส้นทางหลัก: รับไฟล์เสียง → STT → intent inference → คืน action ให้แอพกดปุ่ม

### Request

- `Content-Type: multipart/form-data`
- field ชื่อ **`audio`** (ต้องชื่อนี้เป๊ะๆ) = ไฟล์เสียงตาม [spec ไฟล์เสียง](#8-spec-ของไฟล์เสียง)

ตัวอย่างด้วย curl:

```bash
curl -s -X POST http://localhost:8000/v1/command \
  -F "audio=@fixture.wav;type=audio/wav"
```

### Response 200 — จับ intent ได้

```json
{
  "request_id": "0f8a9c2e-4b1d-4e6a-9c3f-7d2b5a1e8f60",
  "transcript": "วัดความดันผู้ใหญ่",
  "intent": "START_BP_ADULT",
  "action": {
    "type": "PRESS",
    "target": "start_bp_adult",
    "confirm": false
  },
  "confidence": 1.0,
  "timings_ms": {
    "stt": 1200,
    "intent": 4,
    "total": 1250
  }
}
```

transcript ตรงกับ phrase ใน registry เป๊ะๆ (exact containment) → `confidence` = **1.0** เสมอ

### Response 200 — ไม่เข้าใจคำสั่ง (UNKNOWN)

```json
{
  "request_id": "3b7e1d5a-9c2f-4a8b-b6e0-1f4d7c9a2e53",
  "transcript": "วัดความดันเด็ก",
  "intent": "UNKNOWN",
  "action": {
    "type": "NONE",
    "target": null
  },
  "confidence": 0.93,
  "timings_ms": {
    "stt": 1150,
    "intent": 3,
    "total": 1190
  }
}
```

ตัวอย่างนี้คือเคส **ambiguous โดยเจตนา**: "วัดความดันเด็ก" กำกวมระหว่าง `START_BP_TEEN` (เด็กโต) กับ `START_BP_INFANT` (เด็กเล็ก/ทารก) — ทางการแพทย์เดาผิดอันตราย (แรงบีบ cuff ต่างกัน) จึงต้องตอบ `UNKNOWN` แล้วให้แอพถามผู้ใช้ให้ระบุ สังเกตว่า `confidence` สูง (0.93) ได้ — ดู [ความหมายของ confidence ตอน UNKNOWN](#6-หลัก-never-guess-press-และความหมายของ-confidence)

### Field ของ response (ใช้ร่วมกับ `/v1/command/text`)

| Field | Type | ความหมาย |
|---|---|---|
| `request_id` | string (UUID) | id ต่อ request สำหรับ trace/log correlation |
| `transcript` | string | ข้อความที่ STT ถอดได้ (endpoint text: echo ข้อความ input กลับ) |
| `intent` | string | id ของ intent ที่ match ได้ (ดู [ตาราง intent](#7-ตาราง-intent)) หรือ `"UNKNOWN"` |
| `action.type` | string | `"PRESS"` \| `"TOGGLE"` \| `"NONE"` |
| `action.target` | string \| null | target ของ action (เช่น `"start_bp_adult"`); เป็น `null` เมื่อ type = `"NONE"` |
| `action.confirm` | boolean (optional, default `false`) | `true` = แอพ**ต้อง**แสดง confirmation dialog ก่อน execute action (ใช้กับปุ่มอันตราย เช่น `power_off`) — field ใหม่แบบ additive, non-breaking; client ที่ไม่รู้จักต้อง ignore ตามกติกา §9 แต่ client ที่ implement แล้วต้องเคารพค่านี้ |
| `confidence` | number (0–1) | คะแนนความมั่นใจของ intent match — ดู [never-guess-press](#6-หลัก-never-guess-press-และความหมายของ-confidence) |
| `timings_ms.stt` | integer | เวลา STT (ms); endpoint text = `0` |
| `timings_ms.intent` | integer | เวลา intent matching (ms) |
| `timings_ms.total` | integer | เวลารวมทั้ง request (ms) |

**กติกาแอพ:** dispatch ปุ่มจาก `action` เท่านั้น (ห้าม map จากชื่อ `intent` เอง) — ถ้า `action.type == "NONE"` ให้แสดง "ไม่เข้าใจคำสั่ง" และห้ามกดปุ่มใดๆ

---

## 4. POST /v1/command/text

เหมือน `/v1/command` ทุกอย่าง แต่รับข้อความตรงๆ ข้ามขั้น STT — เอาไว้จูน/regression-test ตัว intent matcher โดยไม่ต้องมีไฟล์เสียง

### Request

- `Content-Type: application/json`

```json
{
  "text": "วัดความดังผู้ใหญ่"
}
```

### Response 200

```json
{
  "request_id": "8c1d4f7a-2e9b-4c3d-a5f8-6b0e9d2c7a14",
  "transcript": "วัดความดังผู้ใหญ่",
  "intent": "START_BP_ADULT",
  "action": {
    "type": "PRESS",
    "target": "start_bp_adult",
    "confirm": false
  },
  "confidence": 0.94,
  "timings_ms": {
    "stt": 0,
    "intent": 5,
    "total": 6
  }
}
```

ตัวอย่างนี้คือเคส **fuzzy match**: "วัดความดังผู้ใหญ่" (whisper ถอด "ดัน" เพี้ยนเป็น "ดัง") ไม่ contain phrase ไหนตรงๆ แต่ fuzzy score กับ "วัดความดันผู้ใหญ่" ≈ 0.94 (~0.9) ผ่าน threshold → match `START_BP_ADULT` ส่วน input ที่ contain phrase ตรงๆ จะได้ `confidence` = 1.0 (exact stage)

ข้อแตกต่างจาก `/v1/command`:
- `transcript` = ข้อความ input เป๊ะๆ (echo กลับ)
- `timings_ms.stt` = `0` เสมอ
- ใช้ได้แม้โมเดล STT ยังไม่ warm (ไม่แตะ STT engine) — แต่ถ้า implementation เลือก gate ด้วย warm เหมือนกัน ให้ระบุใน README ของ backend; ค่า default ของ contract คือ **ไม่ gate**

---

## 5. Error cases

Error body ใช้รูปแบบเดียวกันทุก endpoint:

```json
{
  "error": {
    "code": "<ERROR_CODE>",
    "message": "<คำอธิบายอ่านรู้เรื่อง>"
  }
}
```

| HTTP | `error.code` | เมื่อไหร่ | endpoint |
|---|---|---|---|
| 400 | `MISSING_AUDIO_FIELD` | multipart ไม่มี field ชื่อ `audio` | `/v1/command` |
| 400 | `INVALID_AUDIO` | ไฟล์ไม่ใช่ WAV ที่อ่านได้ / sample rate ไม่ใช่ 16kHz / ไม่ใช่ mono / ไม่ใช่ PCM16 / ยาวเกิน 10s | `/v1/command` |
| 400 | `INVALID_TEXT` | body ไม่ใช่ JSON ที่ถูกต้อง / ไม่มี field `text` / `text` ว่างเปล่าหรือเป็น whitespace ล้วน | `/v1/command/text` |
| 503 | `MODEL_NOT_READY` | โมเดล STT ยังไม่ warm (กำลังโหลด) | `/v1/command` |

### ตัวอย่าง 400 — ไม่มี field audio

```json
{
  "error": {
    "code": "MISSING_AUDIO_FIELD",
    "message": "multipart form must contain a file field named 'audio'"
  }
}
```

### ตัวอย่าง 400 — ไฟล์เสียงอ่านไม่ได้/ผิด spec

backend validate WAV จริงทีละคุณสมบัติ (sample rate, channels, bit depth, ความยาว) — `message` ต้องบอกว่า**ผิดตรงไหน** เช่น:

```json
{
  "error": {
    "code": "INVALID_AUDIO",
    "message": "audio sample rate is 44100 Hz; expected 16000 Hz (WAV 16kHz mono PCM16, max 10 seconds)"
  }
}
```

ตัวอย่าง message อื่นๆ: ไม่ใช่ mono (`"audio has 2 channels; expected mono"`), ไม่ใช่ PCM16 (`"audio sample width is 8-bit; expected 16-bit PCM"`), ยาวเกิน (`"audio is 12.3 seconds; max 10 seconds"`), อ่าน RIFF ไม่ได้ (`"file is not a readable WAV (RIFF) file"`)

### ตัวอย่าง 400 — text ว่าง (รวม whitespace ล้วน)

`text` ว่างเปล่า หรือเป็น whitespace ล้วน (เช่น `"   "`) → 400 `INVALID_TEXT`

```json
{
  "error": {
    "code": "INVALID_TEXT",
    "message": "body must be JSON with a non-empty 'text' field"
  }
}
```

### ตัวอย่าง 503 — โมเดลยังไม่พร้อม

```json
{
  "error": {
    "code": "MODEL_NOT_READY",
    "message": "STT model is still loading; poll /v1/healthz until warm=true"
  }
}
```

**ฝั่ง Android:** เจอ 503 → แสดงข้อความสุภาพ "ระบบกำลังเตรียมพร้อม กรุณารอสักครู่" (health chip จะยังแดง/เหลืองอยู่แล้วจากการ poll healthz)

---

## 6. หลัก never-guess-press และความหมายของ confidence

**Core principle ของทั้งระบบ:** ถ้าไม่มั่นใจ ห้ามกด — การไม่ทำอะไรเลยดีกว่ากดผิดปุ่ม

- `confidence` คือคะแนนของ intent matcher (0–1):
  - **exact phrase containment** (หลัง normalize + strip particle) → confidence = **1.0** — exact stage เป็น **longest-match-wins ข้ามทุก intent**; ถ้า phrase ยาวสุดที่ contain มีความยาวเท่ากันแต่คนละ intent → `UNKNOWN` (ambiguous, never-guess-press)
  - **fuzzy match** เป็น **hybrid** ของ RapidFuzz: ใช้ `fuzz.partial_ratio` เมื่อ input **ยาวกว่า** phrase, ใช้ `fuzz.ratio` เมื่อ input **สั้นกว่าหรือเท่ากับ** phrase → confidence = score/100 ของคู่ที่ดีที่สุด
- **threshold:** `fuzzy_threshold` ใน `intents.yaml` (default **82** → 0.82) — match ที่ดีที่สุดไม่ผ่านเกณฑ์ของ phrase นั้นๆ ⇒ ตอบ `intent = "UNKNOWN"`
- **gated phrases:** phrase ที่ถูก mark เป็น gated (คำสั้น/คำกว้างที่เสี่ยงเดามั่ว) ใช้เกณฑ์ **threshold+10** (default 92 → 0.92) แทน base threshold
- เมื่อ `UNKNOWN`:
  - `action = {"type": "NONE", "target": null}` เสมอ
  - `confidence` = **best score ที่ไม่ผ่านเกณฑ์ของ phrase นั้นๆ** — เพราะ gated phrases ใช้เกณฑ์ threshold+10 ค่านี้จึง**อาจเกิน base threshold ได้** (เช่น 0.85 บน gated phrase ก็ยังเป็น UNKNOWN) และเคส ambiguous (exact tie หรือคำกำกวมอย่าง "วัดความดันเด็ก") ค่าอาจสูงมาก — มีไว้ให้ debug/จูนเท่านั้น **ห้าม**แอพเอาไปตัดสินใจกดเอง
  - แอพต้องแสดง "ไม่เข้าใจคำสั่ง" (หรือถามให้ระบุ กรณี ambiguous) และ **ห้ามกดปุ่มใดๆ**
- คำโดดพยางค์เดียว/คำกว้าง **ห้าม** เป็น exact phrase ใน registry — ต้องเป็น gated phrase ให้ fuzzy + threshold+10 ตัดสิน เพื่อกันการเดามั่ว
- confidence **ไม่ใช่** ความน่าจะเป็นเชิงสถิติ — เป็นคะแนน similarity ของ rule-based matcher เท่านั้น ห้ามตีความข้าม version

---

## 7. ตาราง intent

Registry อยู่ที่ `intents.yaml` (bind-mount, hot-reload ต่อ request ด้วย mtime check) — ตารางนี้คือชุด MVP สำหรับ mock UI ของแอพ Patient Vital Signs Monitor (ปุ่มคอลัมน์ขวาของหน้าจอ monitor — ดูรูปอ้างอิง `docs/android-ui-ref/S__35872773.jpg`); เพิ่ม synonym ได้ผ่าน registry โดยไม่ต้องแก้ contract

phrases ทุกตัวถูก normalize ด้วย pipeline เดียวกับ input ตอนโหลด registry (lowercase, ตัด space) — variant ที่ปน Latin เช่น "เปิด EKG" ที่ whisper อาจถอดมาจึง match ได้

| intent | action.type | action.target | action.confirm | ตัวอย่างวลี |
|---|---|---|---|---|
| `START_BP_ADULT` | `PRESS` | `start_bp_adult` | `false` | วัดความดันผู้ใหญ่, เริ่มวัดความดันผู้ใหญ่, วัดความดัน, เริ่มวัดความดัน, สตาร์ทบีพี, บีพีผู้ใหญ่, วัดความดันโหมดผู้ใหญ่ |
| `START_BP_ADULT_FAT` | `PRESS` | `start_bp_adult_fat` | `false` | วัดความดันผู้ใหญ่ตัวใหญ่, วัดความดันคนตัวใหญ่, วัดความดันผู้ใหญ่อ้วน, วัดความดันคนอ้วน, บีพีผู้ใหญ่ตัวใหญ่ |
| `START_BP_TEEN` | `PRESS` | `start_bp_teen` | `false` | วัดความดันวัยรุ่น, วัดความดันเด็กโต, บีพีวัยรุ่น, บีพีเด็กโต |
| `START_BP_INFANT` | `PRESS` | `start_bp_infant` | `false` | วัดความดันทารก, วัดความดันเด็กทารก, วัดความดันเด็กเล็ก, บีพีทารก, บีพีเด็กเล็ก |
| `PRESS_CUFF_SIZE` | `PRESS` | `cuff_size` | `false` | ขนาดคัฟ, เปลี่ยนขนาดคัฟ, ขนาดผ้าพันแขน, เปลี่ยนขนาดผ้าพันแขน, คัฟไซส์ |
| `TOGGLE_RR` | `TOGGLE` | `rr` | `false` | เปิดอาร์อาร์, ปิดอาร์อาร์, เปิดวัดการหายใจ, ปิดวัดการหายใจ, เปิดrr, ปิดrr |
| `TOGGLE_EKG` | `TOGGLE` | `ekg` | `false` | เปิดอีเคจี, ปิดอีเคจี, เปิดคลื่นไฟฟ้าหัวใจ, ปิดคลื่นไฟฟ้าหัวใจ, เปิดekg, ปิดekg |
| `TOGGLE_O2S` | `TOGGLE` | `o2s` | `false` | เปิดโอทูเอส, ปิดโอทูเอส, เปิดออกซิเจน, ปิดออกซิเจน, เปิดo2s, ปิดo2s |
| `POWER_OFF` | `PRESS` | `power_off` | **`true`** | ปิดเครื่อง, ปิดมอนิเตอร์, ปิดจอมอนิเตอร์ |
| `UNKNOWN` | `NONE` | `null` | `false` | ทุกอย่างที่ไม่ผ่านเกณฑ์ หรือ ambiguous เช่น "วันนี้อากาศดีนะ", "วัดความดันเด็ก" |

หมายเหตุสำคัญ:
- **"วัดความดัน"/"เริ่มวัดความดัน" เฉยๆ = `START_BP_ADULT` โดยเจตนา** — ตรงกับ default mode "Adult" ของเครื่องจริง (เหตุผล+ข้อจำกัดบันทึกใน ADR-0004)
- **"วัดความดันเด็ก" เฉยๆ ต้องได้ `UNKNOWN`** — กำกวมระหว่าง Teen/Infant, ทางการแพทย์เดาผิดอันตราย (แรงบีบ cuff ต่างกัน) แอพต้องถามผู้ใช้ให้ระบุ; ห้ามใส่วลีนี้เป็น phrase ใน registry
- `POWER_OFF` เป็นปุ่มอันตราย (ปุ่ม OFF สีแดงล่างสุดของ monitor) → `confirm: true` แอพต้องแสดง confirmation dialog ก่อนกดจริง
- `TOGGLE` เป็นการสลับสถานะ — แอพเป็นคนถือ state on/off เอง (backend ไม่รู้สถานะปุ่ม RR/EKG/O2S)

---

## 8. Spec ของไฟล์เสียง

ไฟล์ที่ส่งเข้า `/v1/command` (field `audio`) ต้องเป็น:

| คุณสมบัติ | ค่า |
|---|---|
| Container | WAV (RIFF) |
| Sample rate | 16,000 Hz (16kHz) |
| Channels | 1 (mono) |
| Sample format | PCM 16-bit signed little-endian (PCM16) |
| ความยาว | ≤ 10 วินาที |

- ผิด spec ข้อใดข้อหนึ่ง → **400 `INVALID_AUDIO`** (backend ไม่ resample/แปลงให้ — client ต้องส่งให้ถูก)
- ฝั่ง Android: อัดด้วย `AudioRecord` 16kHz mono PCM16 แล้วห่อ WAV header client-side ก่อน POST

---

## 9. กติกา versioning

- ทุก endpoint อยู่ใต้ prefix **`/v1/`**
- **Breaking change** ต้องขึ้น **`/v2/`** ใหม่ (v1 เดิมคงพฤติกรรมไว้) — breaking ได้แก่:
  - ลบ/เปลี่ยนชื่อ endpoint, field, หรือค่า enum (`intent`, `action.type`)
  - เปลี่ยน type ของ field ที่มีอยู่
  - เปลี่ยนความหมายของ status code / เงื่อนไข error
  - เปลี่ยน spec ไฟล์เสียงให้เข้มขึ้น
- **Non-breaking** ทำใน v1 ได้เลย:
  - เพิ่ม field ใหม่ใน response (client ต้อง ignore field ที่ไม่รู้จัก — **กติกาบังคับฝั่ง client**)
  - เพิ่ม intent ใหม่ใน registry (client dispatch จาก `action` อยู่แล้ว จึงรองรับโดยอัตโนมัติถ้า `action.type`/`target` เป็นค่าที่รู้จัก; ค่า `action` ใหม่ที่ไม่รู้จักให้ปฏิบัติเหมือน `NONE`)
- schema version ของ `intents.yaml` (`version: 1`) เป็นคนละแกนกับ API version
- ทุกการแก้ contract ต้องอัพเดตไฟล์นี้ + `docs/api/openapi.yaml` ให้ตรงกันใน PR เดียว

---

## 10. Flow สรุป

```mermaid
sequenceDiagram
    participant App as Android app
    participant API as voice-api (Docker :8000)
    App->>API: GET /v1/healthz (poll 10s)
    API-->>App: {"warm": true}
    App->>API: POST /v1/command (multipart audio=WAV 16kHz mono PCM16)
    API->>API: STT (whisper) → transcript
    API->>API: IntentMatcher (normalize → exact longest-match → fuzzy hybrid ratio/partial_ratio, gated +10)
    alt ผ่านเกณฑ์ (exact=1.0 หรือ fuzzy ≥ threshold ของ phrase)
        API-->>App: intent + action {type,target,confirm} + confidence
        App->>App: confirm=true → แสดง confirmation dialog ก่อน
        App->>App: CommandDispatcher กดปุ่ม monitor ตาม action (เช่น Start BP Adult)
    else ไม่ผ่านเกณฑ์ / ambiguous (never-guess-press)
        API-->>App: intent=UNKNOWN, action={NONE,null}
        App->>App: แสดง "ไม่เข้าใจคำสั่ง" — ไม่กดอะไร
    end
```
