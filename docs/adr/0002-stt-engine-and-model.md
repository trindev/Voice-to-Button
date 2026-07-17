# ADR-0002: STT engine = faster-whisper (CT2 int8), model = small default (Thonburian/medium ตัดสินด้วย benchmark Sprint 2)

## Status
Accepted — 2026-07-17 (model เลือก final ด้วย benchmark gate ใน Sprint 2)

## Context
ต้องถอดเสียงคำสั่งภาษาไทยสั้นๆ (1-3s) บน **CPU-only ใน Docker/OrbStack** (container บน macOS ไม่เห็น GPU/Metal) โดย STT คือขั้นที่กิน latency มากสุดใน budget E2E p50 ≤ 2.5s และ Thai accuracy คือความเสี่ยงอันดับ 1 ของโปรเจกต์

ทางเลือกที่พิจารณา: faster-whisper (CTranslate2), whisper.cpp, Vosk, cloud STT (Google/Azure)

## Decision
- Engine: **faster-whisper (CTranslate2) quantize int8, CPU** — interface `SttEngine` + `StubEngine` สำหรับ CI/walking skeleton (`STT_ENGINE=whisper|stub`)
- Model: `WHISPER_MODEL=small` เป็น default (Systran/faster-whisper-small, CT2 พร้อมใช้) — Sprint 2 benchmark เทียบ **Thonburian Thai fine-tune** (biodatlab/whisper-th-small-combined แปลงด้วย `scripts/convert_model.py` → `/models/thonburian-small-ct2`) แล้วเลือกตัวชนะ; `medium` = accuracy mode opt-in (RAM ~6GB)
- Decode คงที่ในโค้ด: `language="th"`, `beam_size=1`, `vad_filter=True`, `condition_on_previous_text=False`, `initial_prompt` bias ด้วย vocabulary คำสั่ง
- Weights อยู่ใน named volume `models` (`HF_HOME=/models`) — ห้าม commit ลง git

ที่ไม่เลือก:

- **Vosk** — เร็วบน CPU แต่**ไม่มี model ภาษาไทย** → ตกทันที
- **whisper.cpp** — จุดขายคือ Metal acceleration ซึ่ง**เสียไปใน container** เหลือ CPU ที่ CT2 int8 ทำได้ดีกว่า/เท่ากันโดย ecosystem Python integrate ง่ายกว่า (ไม่ต้อง FFI/subprocess)
- **Cloud STT** — accuracy ไทยดีแต่**ขัด constraint**: story คือ backend self-hosted ใน Docker เป็นของที่เดโม่ และเพิ่ม dependency network ภายนอกวันงาน

## Consequences
- (+) STT ~1-1.5s บน small int8 → อยู่ใน budget; medium เป็น escape hatch ด้าน accuracy
- (+) Offline สมบูรณ์ — เดโม่ไม่พึ่ง internet; Thai fine-tune + initial_prompt + fuzzy matcher ช่วยดูดซับ near-miss
- (−) Accuracy คำสั่งไทยยังไม่ยืนยันจนกว่า `make eval` ≥85% (gate Sprint 2); ตกเกณฑ์ → สลับ Thonburian/medium
- (−) โหลด model ครั้งแรกช้า → healthz `warm` flag + start_period 120s; volume ทำให้ครั้งถัดไปเร็ว
- (−) ต้อง maintain conversion script สำหรับ Thonburian (HF → CT2)

## Addendum 2026-07-17 — anti-hallucination segment gate

จากการทดสอบเสียงจริงผ่านไมค์: เสียงคุณภาพต่ำ/ขยะทำให้ whisper **หลอนเป็นคำสั่งจริง**
(เพราะ initial_prompt ใส่วลีคำสั่งไว้ — เจอ live: เสียงเพี้ยน → "โอทูเอส ปิดเครื่อง" → POWER_OFF conf 1.0)
จึงเพิ่ม gate ใน `whisper_engine.filter_segments()`:

- ทิ้ง segment ที่ `no_speech_prob > 0.6` **และ** `avg_logprob < -1.0` (heuristic มาตรฐานของ Whisper)
- ยุบ segment ที่ซ้ำติดกัน (ลายเซ็น hallucination loop เช่น "วัดความดันทารุ วัดความดันทารุ")
- ทุกการทิ้ง/ยุบ log ไว้ (`voice_api.stt`) เพื่อดูผลจูนใน Sprint 2

transcript ที่ว่างหลัง gate → intent UNKNOWN ตาม never-guess-press (ทิ้งดีกว่ากดผิด)
ค่า threshold ต้องทวนอีกครั้งกับ eval corpus ใน Sprint 2 พร้อมพิจารณาลดวลีคำสั่งใน initial_prompt
