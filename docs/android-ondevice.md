# แอพเวอร์ชันออฟไลน์ (on-device single APK)

> APK เดียวจบ — พูดไทย → กดปุ่ม ได้ในเครื่องโดย**ไม่ต้องมี backend / ไม่ต้องมีเน็ต**
> การตัดสินใจเชิงสถาปัตยกรรมอยู่ใน [ADR-0005](adr/0005-on-device-single-apk.md)

## มันคืออะไร

แอพ Android เดิมมี 2 **flavor** (build ได้ทั้งคู่จากโค้ดชุดเดียว UI/dispatcher ร่วมกัน):

| flavor | STT + intent | ต้องมี backend? | ขนาด APK | applicationId |
|---|---|---|---|---|
| **cloud** (เดิม) | ส่งเสียงไป voice-api | ใช่ | ~10MB | `com.trindev.voicemonitor` |
| **onDevice** (ใหม่) | whisper + matcher **ในเครื่อง** | **ไม่** | ~476MB | `com.trindev.voicemonitor.ondevice` |

`onDevice` ฝัง **sherpa-onnx (whisper offline int8)** + **พอร์ต intent matcher เป็น Kotlin** —
ทำงานออฟไลน์ล้วน, ลบ `INTERNET` permission ทิ้ง, ติดตั้งคู่กับ cloud ได้ (คนละ applicationId)

## วิธี build (headless, ไม่ต้องใช้ Android Studio)

โมเดล (~375MB) และ native AAR (~49MB) **ไม่อยู่ใน git** (กติกา no-weights) — ต้องดึงก่อน build:

```sh
# 1) ดึง AAR + โมเดล whisper (ครั้งเดียว; ต่อเน็ตครั้งนี้ครั้งเดียว)
scripts/fetch-ondevice-assets.sh          # default = โมเดล small (แม่นกว่า)
#   MODEL=base scripts/fetch-ondevice-assets.sh   # เล็กกว่า/แม่นน้อยกว่า

# 2) (ถ้าแก้ intents.yaml) คอมไพล์ registry ใหม่ลง assets
#    ต้องมี python + deps ของ backend (pythainlp rapidfuzz pyyaml)
#    (ตั้งแต่ v0.5.0 ไฟล์อยู่ที่ src/main/assets — ใช้ร่วมทั้ง 2 flavor ดู ADR-0006)
PYTHONPATH=backend python scripts/compile_intents.py \
  > android/app/src/main/assets/intents_compiled.json

# 3) build APK
cd android && ./gradlew assembleOnDeviceDebug
#   -> app/build/outputs/apk/onDevice/debug/app-onDevice-debug.apk
```

> ถ้าเปลี่ยนขนาดโมเดล ต้องแก้ให้ตรงกัน 2 จุด: `MODEL` ตอนรัน fetch script และค่าคงที่
> `MODEL_PREFIX` ใน `SherpaStt.kt`

## วิธีติดตั้ง + ใช้งาน

```sh
adb install -r android/app/build/outputs/apk/onDevice/debug/app-onDevice-debug.apk
# เปิดแอพ → รอ health chip ขึ้นเขียว "on-device/whisper-small" (โหลดโมเดลครั้งแรกสักครู่)
# กดปุ่ม Voice ค้าง พูด "วัดความดันผู้ใหญ่" แล้วปล่อย  หรือกดปุ่ม Replay ทดสอบ
```

ไม่ต้องตั้ง Base URL, ไม่ต้อง `adb reverse`, ไม่ต้องเปิด backend — มันออฟไลน์จริง
(ทดสอบได้: ปิด Wi-Fi/เน็ตทั้งหมดแล้วยังใช้ได้)

## ชุดคำสั่ง — ครบทุก phrase เท่ากับ backend

matcher ที่พอร์ตเป็น Kotlin ใช้ registry ตัวเดียวกับ backend (คอมไพล์จาก `backend/intents.yaml`)
จึงเข้าใจ **ทุก phrase / ทุก intent เท่ากับฝั่ง cloud เป๊ะ** รวมกฎ never-guess-press ครบ:
single-token gating, extendable-stem guard (ADR-0003), fuzzy hybrid, ambiguity → UNKNOWN,
`POWER_OFF` ต้อง confirm — พิสูจน์ด้วย unit test 16 เคส (`testOnDeviceDebugUnitTest`) เทียบ
registry จริง (ดูตารางคำสั่งเต็มใน [user-manual.html](user-manual.html) หัวข้อ 4)

## ⚠️ ข้อจำกัดสำคัญ: ความแม่นของ STT บนเครื่อง

โมเดล whisper multilingual ฟรี (base/small) ผ่าน sherpa-onnx **ถอดภาษาไทยได้แย่กว่า backend มาก**:
ตัด output สั้น (~15 ตัวอักษร) และเพี้ยน เพราะ (1) เป็น multilingual ไม่ใช่ Thai fine-tune
(2) ไม่มี `initial_prompt` bias คำสั่ง (sherpa ไม่รองรับ) (3) greedy decoder ตัดสั้น

ผลจริง (โมเดล small, ทดสอบบน emulator):
- ✅ "วัดความดันผู้ใหญ่" → ถอดได้ "วัดความดัน" → **START_BP_ADULT** conf 1.00 (คำสั่งหลักใช้ได้)
- ❌ คำสั่งอื่นหลายตัวถูกถอดเพี้ยน → ตกเป็น UNKNOWN (ปลอดภัย ไม่กดมั่ว แต่ไม่สะดวก)

**สรุป**: on-device พิสูจน์ว่าออฟไลน์ทำงานได้จริงและปลอดภัย และคำสั่งหลักใช้ด้วยเสียงได้ —
แต่ถ้าต้องการความแม่นระดับใช้งานจริงทุกคำสั่ง ให้ใช้ **cloud flavor** หรือทำ roadmap ด้านล่าง

## Roadmap ยกระดับความแม่น on-device

1. **whisper.cpp แทน sherpa** — decoder ไม่ตัดสั้น + รองรับ `initial_prompt` (แต่ต้อง build native NDK)
2. **Thonburian Thai fine-tune → ONNX/ggml** — โมเดลไทยโดยเฉพาะ (backend ใช้ biodatlab/whisper-th)
3. วัดผลด้วย **eval corpus ชุดเดียวกับ Sprint 2** เทียบ on-device vs cloud ก่อนเลือกใช้จริง

## โครงสร้างโค้ด (seam)

```
src/main/.../engine/VoiceEngine.kt        # interface ร่วม (recognize/status)
src/main/.../ondevice/
    ThaiText.kt          # normalize input + RapidFuzz ratio/partial_ratio
    CompiledRegistry.kt  # โหลด intents_compiled.json
                         #   (2 ไฟล์นี้ย้ายจาก onDevice → main ตั้งแต่ v0.5.0 —
                         #    ทั้ง 2 flavor ใช้ตอนตั้งค่าคำสั่งเสียงในแอพ ดู ADR-0006)
src/main/assets/intents_compiled.json       # registry คอมไพล์แล้ว (committed)
src/cloud/.../engine/                      # CloudVoiceEngine (โพสต์ backend) + Factory
src/onDevice/.../engine/                    # OnDeviceVoiceEngine + Factory
src/onDevice/.../ondevice/
    SherpaStt.kt         # ห่อ sherpa-onnx OfflineRecognizer (whisper)
    OnDeviceMatcher.kt   # พอร์ต matcher.py (exact/guard/fuzzy)
src/onDevice/assets/whisper/*.onnx          # โมเดล (gitignored, ดึงด้วย fetch script)
```

`MonitorViewModel` เรียกผ่าน `VoiceEngine` เท่านั้น → UI, dispatcher, confirm gate, ปุ่มนิ้ว
ใช้ร่วมกันทั้งสอง flavor ไม่ซ้ำโค้ด
