# ADR-0005: On-device single-APK flavor (offline whisper + Kotlin matcher)

วันที่: 2026-07-21 · สถานะ: Accepted (MVP demo variant)

## บริบท

ทีมขอ APK เดียวที่ทำงานได้ครบโดย**ไม่ต้องพึ่ง backend** — พูดไทย → กดปุ่มบนแอพ ได้เลยในเครื่อง
ออฟไลน์ล้วน (ไม่มี network) เดิมสถาปัตยกรรมแยก STT/intent ไว้ที่ backend (ADR-0001) โดยตั้งใจให้
`SttEngine` เป็น seam และ android-app-spec §10 วางทางไว้แล้วว่าจะแยก voice layer เป็นโมดูล on-device
ทีหลัง คำขอนี้คือการทำ §10 บางส่วนให้เร็วขึ้น

## การตัดสินใจ

เพิ่ม **product flavor `onDevice`** ควบคู่ flavor `cloud` เดิม (ไม่ทับของเดิม — ตาม scope rule)
โดยใช้ seam ใหม่ `VoiceEngine` ในโค้ดร่วม:

- `cloud` (default): `CloudVoiceEngine` โพสต์เสียงไป voice-api เหมือนเดิม (APK ~10MB)
- `onDevice`: `OnDeviceVoiceEngine` = **sherpa-onnx (whisper offline, CT int8)** + **พอร์ต intent matcher เป็น Kotlin** ทำงานในเครื่องล้วน ไม่มี INTERNET permission (ลบทิ้งใน manifest ของ flavor)

องค์ประกอบ:
- **STT**: sherpa-onnx AAR (v1.13.4) โมเดล whisper multilingual `small` int8 ฝังใน assets
  (encoder 112MB + decoder 262MB) — `language="th"`, `numThreads=4`
- **Intent matcher**: `OnDeviceMatcher` (Kotlin) พอร์ตตรงจาก `app/intent/matcher.py` — exact
  longest-match-wins, extendable-stem guard (ADR-0003), fuzzy hybrid + gated/extendable +10
  ทุกกฎ never-guess-press เหมือน backend เป๊ะ
- **Compiled registry**: `scripts/compile_intents.py` รัน matcher ตัวจริงเพื่อ export `intents.yaml`
  เป็น `intents_compiled.json` (phrase ที่ normalize + newmm ผ่านแล้ว + flag gated/extendable)
  → Kotlin ไม่ต้องมี Thai tokenizer, normalize เฉพาะ input runtime (ตัด particle + ช่องว่าง + lowercase)
- **น้ำหนักโมเดล/AAR ไม่ commit ลง git** (กติกา no-weights) — ดึงด้วย `scripts/fetch-ondevice-assets.sh`

## ผลลัพธ์และข้อจำกัด

- (+) APK เดียวออฟไลน์จริง: ไม่มี backend, ไม่มี network, `INTERNET` ถูกลบ; `applicationId` ต่าง
  (`.ondevice`) ติดตั้งคู่กับ cloud ได้
- (+) **ทุก phrase ทำงานที่ชั้น intent**: matcher port ผ่าน unit test 16 เคส (เทียบ registry จริง)
  ครบทั้ง 9 intents + guard ความปลอดภัย — เมื่อ STT ถอดถูก คำสั่งทุกตัว map ถูก
- (+) พิสูจน์ E2E บน emulator ออฟไลน์: golden.wav → whisper ในเครื่อง (~1.5–2s) → matcher → ปุ่ม
- (−) **ความแม่นของ STT บนเครื่องคือคอขวด**: whisper multilingual ฟรี (base/small) ผ่าน sherpa-onnx
  ถอดภาษาไทยได้แย่กว่า backend มาก — ตัด output สั้น (~15 ตัวอักษร) และเพี้ยน (ด→ก) เพราะ
  (1) เป็น multilingual ไม่ใช่ Thai fine-tune (2) ไม่มี `initial_prompt` bias คำสั่ง (sherpa ไม่รองรับ)
  (3) greedy decoder ของ sherpa ตัดสั้น ผลคือหลายคำสั่งตกเป็น UNKNOWN (ปลอดภัยแต่ไม่สะดวก)
- (−) APK ~476MB (โมเดล small) — sideload ได้ แต่ Play Store ต้องใช้ Play Asset Delivery

## ทางแก้เรื่องความแม่น (roadmap ถัดไป)

1. **whisper.cpp** (แทน sherpa สำหรับ STT): decoder ไม่ตัดสั้น + รองรับ `initial_prompt` (bias คำสั่ง)
   + ใช้โมเดล ggml เดียวกับตระกูล backend — แต่ต้อง build native (NDK/CMake)
2. **Thonburian Thai fine-tune → ONNX/ggml**: โมเดลไทยโดยเฉพาะ (backend ใช้ biodatlab/whisper-th)
   ยกระดับความแม่นไทยอย่างมาก
3. วัดผลด้วย **eval corpus ชุดเดียวกับ Sprint 2** เทียบ on-device vs cloud ก่อนตัดสินใช้จริง

จนกว่าจะทำข้อ 1–2: **cloud flavor คือตัวหลักสำหรับ demo ที่ต้องการความแม่น**, on-device คือ
ตัวพิสูจน์ feasibility ออฟไลน์ + ทำงานได้จริงกับคำสั่งหลักที่ถอดชัด
