---
name: smoke-test
description: รัน go/no-go smoke ของ stack — start voice-api ใน stub mode, รอ healthz warm, รัน make smoke แล้วรายงานผลพร้อมวิธีอ่าน failure
---

# Smoke Test — go/no-go ของ stack

ใช้ตรวจเร็วๆ ว่า stack ยังทำงาน end-to-end (compose → healthz → intent → command pipeline) ใช้ stub STT จึงเร็วและไม่ต้องโหลดโมเดล

## ขั้นตอน

1. **Start stack ใน stub mode**
   ```bash
   make up-stub
   ```
   (ตั้ง `STT_ENGINE=stub` — StubEngine ตอบ transcript คงที่ "วัดความดันผู้ใหญ่")

2. **รอ healthz warm** — poll จนกว่า `warm` เป็น `true`:
   ```bash
   curl -s http://localhost:8000/v1/healthz
   ```
   คาด `{"status":"ok","engine":"stub",...,"warm":true}` (stub ควร warm แทบทันที; whisper จริงอาจใช้ถึง ~120s ตาม start_period)

3. **รัน smoke**
   ```bash
   make smoke
   ```
   ภายในคือ `scripts/smoke.sh`: รอ healthz warm → `POST /v1/command/text` ด้วย `{"text":"วัดความดันผู้ใหญ่"}` คาด `intent=START_BP_ADULT` → สร้าง fixture WAV ด้วย `scripts/make_fixture.py` → `POST /v1/command` (multipart field `audio`) คาด HTTP 200 + JSON schema ถูกต้อง และใน stub mode คาด `intent=START_BP_ADULT`

4. **รายงานผล** — สรุปเป็นภาษาไทย: PASS/FAIL ต่อ step, ถ้า FAIL แนบ output ที่เกี่ยวข้อง

## วิธีอ่าน failure

| อาการ | สาเหตุที่น่าจะเป็น | ตรวจอะไร |
|---|---|---|
| healthz ต่อไม่ติด (connection refused) | container ไม่ขึ้น / port 8000 ชน | `docker compose ps`, `make logs` |
| healthz ตอบแต่ `warm:false` ค้าง | engine init ค้าง (whisper: โหลดโมเดล/RAM ไม่พอ) | `make logs`, mem_limit 4g, ลอง stub mode |
| `/v1/command/text` ได้ intent อื่น/UNKNOWN | intent matcher หรือ intents.yaml เพี้ยน (threshold, phrases, gating) | `backend/intents.yaml`, `make test` |
| `/v1/command` ได้ 400 | fixture WAV ไม่ใช่ 16kHz mono PCM16 / field ไม่ชื่อ `audio` | `scripts/make_fixture.py`, smoke.sh |
| `/v1/command` ได้ 503 | โมเดลยังไม่ warm ตอนยิง | รอ warm ก่อน (step 2) |
| JSON schema ไม่ตรง | โค้ดเพี้ยนจาก contract | เทียบ `docs/api-contract.md` แจ้ง be+sa |

เสร็จแล้วถ้าไม่ได้จะใช้ stack ต่อ: `make down`
