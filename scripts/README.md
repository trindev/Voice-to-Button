# scripts/

สคริปต์ช่วยเหลือฝั่ง backend — ทุกตัวรันจาก root ของ repo

| ไฟล์ | หน้าที่ |
|---|---|
| `make_fixture.py` | สร้าง WAV fixture สังเคราะห์ (sine 440 Hz, 16 kHz mono PCM16, 2 วินาที) ที่ `scripts/fixtures/tone.wav` — ใช้ stdlib ล้วน ไม่ต้องติดตั้งอะไร |
| `smoke.sh` | smoke test end-to-end กับ backend ที่รันอยู่ (`make smoke`) |
| `mic-test.sh` | อัดเสียงจากไมค์ Mac N วินาที แล้วยิงเข้า `POST /v1/command` ของ backend ที่รันอยู่ — ต้อง `brew install sox` ก่อน |
| `convert_model.py` | แปลง Whisper checkpoint จาก Hugging Face เป็น CTranslate2 int8 สำหรับ faster-whisper |
| `requirements-convert.txt` | dependencies ของ `convert_model.py` เท่านั้น (torch/transformers/ctranslate2) — **ห้าม** ใส่ลง `backend/requirements.txt` เด็ดขาด |

## แปลงโมเดล Thonburian (biodatlab/whisper-th-small-combined) → CT2 int8

การแปลงต้องใช้ torch + transformers ซึ่งหนักมาก เราจึงรันใน container แยกแบบใช้แล้วทิ้ง
แล้วเขียนผลลัพธ์ลง named volume `models` เดียวกับที่ `voice-api` mount ไว้ที่ `/models`

1. หา "ชื่อจริง" ของ volume ก่อน (ปกติคือ `<ชื่อโฟลเดอร์โปรเจกต์>_models` เช่น `voice_models`):

   ```sh
   docker volume ls | grep models
   ```

2. รันการแปลง (ดาวน์โหลด checkpoint จาก HF แล้วเขียนผลไปที่ `/models/thonburian-small-ct2`):

   ```sh
   docker run --rm \
     -v voice_models:/models \
     -v "$(pwd)/scripts:/scripts:ro" \
     -e HF_HOME=/models \
     python:3.11-slim \
     bash -c "pip install --no-cache-dir -r /scripts/requirements-convert.txt && python /scripts/convert_model.py"
   ```

   ปรับแต่งได้ด้วย argument เช่น `--model`, `--output`, `--quantization`, `--force`
   (ค่า default: `biodatlab/whisper-th-small-combined` → `/models/thonburian-small-ct2`, int8)

3. ชี้ backend ไปที่โมเดลที่แปลงแล้ว:

   ```sh
   WHISPER_MODEL=/models/thonburian-small-ct2 make up
   ```

หมายเหตุ:

- น้ำหนักโมเดล (weights) อยู่ใน volume เท่านั้น — **ห้าม commit ลง git**
- ถ้า checkpoint ไม่มี `tokenizer.json` สคริปต์จะ retry โดยไม่ copy ไฟล์นั้นและพิมพ์ warning —
  ให้ตรวจคุณภาพ transcription ก่อนใช้จริง (Sprint 2 มี `make bench` / `make eval` เป็น gate)
- การเลือกโมเดล (small ธรรมดา vs Thonburian vs medium) ตัดสินด้วย benchmark บนเครื่อง demo จริงใน Sprint 2
