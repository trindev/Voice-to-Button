# Android app — Voice Monitor

แอพ Android ของโปรเจค Voice-to-Button (Kotlin 2.1 + Jetpack Compose, single activity, `minSdk 26` / `targetSdk 35`, package `com.trindev.voicemonitor`) ตัวแอพเป็น **mock UI ของ Patient Vital Signs Monitor** (9 ปุ่มตาม ADR-0004) ซ้อนด้วย **voice layer**: กดปุ่มไมค์ค้างเพื่ออัดเสียง (push-to-talk) → ส่ง WAV ไป backend `voice-api` (`POST /v1/command`) → รับ intent/action กลับมาแล้ว `CommandDispatcher` กดปุ่มบนจอให้จริง ตามหลัก never-guess-press (`UNKNOWN` = ไม่กดอะไร, `POWER_OFF` ต้องมี confirmation dialog เสมอ)

- สเปคฉบับเต็ม: [../docs/android-app-spec.md](../docs/android-app-spec.md)
- คู่มือผู้ใช้ (ไทย มี screenshot + วิธี config): [../docs/user-manual.html](../docs/user-manual.html)
- API contract: [../docs/api-contract.md](../docs/api-contract.md)
- เวอร์ชันออฟไลน์ (flavor `onDevice`): [../docs/android-ondevice.md](../docs/android-ondevice.md) · [ADR-0005](../docs/adr/0005-on-device-single-apk.md)

## สอง flavor: cloud / onDevice

แอพ build ได้ **2 flavor จากโค้ดชุดเดียว** (UI + `CommandDispatcher` + confirm gate ใช้ร่วมกันผ่าน seam `VoiceEngine`) — ต่างกันเฉพาะชั้น STT + intent:

| flavor | STT + intent | ต้องมี backend? | ขนาด APK | applicationId |
|---|---|---|---|---|
| **cloud** (เดิม, default) | ส่ง WAV ไป `voice-api` (`POST /v1/command`) | ใช่ | ~9MB | `com.trindev.voicemonitor` |
| **onDevice** (ใหม่) | whisper (sherpa-onnx) + matcher พอร์ต Kotlin **ในเครื่อง** | **ไม่** — ออฟไลน์ล้วน, ลบ `INTERNET` permission | ~476MB | `com.trindev.voicemonitor.ondevice` |

`applicationId` ต่างกัน (onDevice เติม suffix `.ondevice`) จึง **ติดตั้งคู่กันบนเครื่องเดียวได้**
รายละเอียด build/limitations ของ onDevice ดู [../docs/android-ondevice.md](../docs/android-ondevice.md)

## Prerequisites (build แบบ headless — ไม่ต้องใช้ Android Studio)

ต้องมี 2 อย่าง:

1. **JDK 17**
2. **Android SDK** (platform 35 + build-tools + platform-tools/`adb`)

บนเครื่อง dev เดิมติดตั้งผ่าน brew ไว้แล้ว:

```bash
brew install openjdk@17 android-commandlinetools
# SDK อยู่ที่ /opt/homebrew/share/android-commandlinetools
```

จากนั้นบอกตำแหน่ง SDK ให้ Gradle รู้ **อย่างใดอย่างหนึ่ง** (ไฟล์ `android/local.properties` เป็น untracked — clone ใหม่ต้องสร้างเอง ไม่งั้น `./gradlew` fail ด้วย "SDK location not found"):

```bash
# วิธีที่ 1: สร้าง android/local.properties
echo 'sdk.dir=/opt/homebrew/share/android-commandlinetools' > local.properties

# วิธีที่ 2: export env var แทน
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

(อุปกรณ์จริง/emulator: งานติดตั้งและเปิด USB debugging เป็นของ human tech lead ตามข้อจำกัดใน CLAUDE.md)

## Build / Test / Install

รันจากโฟลเดอร์ `android/`. เมื่อมี 2 flavor แล้ว **ทุก task ต่อท้ายด้วยชื่อ flavor** (`Cloud` / `OnDevice`) — ไม่มี `assembleDebug` แบบไม่ระบุ flavor ให้ install/test อีก:

```bash
# --- cloud flavor (เดิม เล็ก ต้องมี backend) ---
./gradlew assembleCloudDebug        # build APK cloud
./gradlew testCloudDebugUnitTest    # unit tests (29 เคส: dispatch/net/voice)
./gradlew installCloudDebug         # build + install ลงอุปกรณ์/emulator ที่ต่ออยู่

# --- onDevice flavor (ออฟไลน์ล้วน ใหญ่) ---
# ต้องดึง AAR + โมเดล (ไม่อยู่ใน git) ก่อน build ครั้งแรก — ดู ../docs/android-ondevice.md
./gradlew assembleOnDeviceDebug     # build APK onDevice
./gradlew testOnDeviceDebugUnitTest # unit tests (+16 เคส matcher port ในเครื่อง)
./gradlew installOnDeviceDebug      # build + install

# --- build ทั้งสอง flavor พร้อมกัน ---
./gradlew assembleDebug             # = assembleCloudDebug + assembleOnDeviceDebug (onDevice ต้องดึง asset ไว้ก่อน)
```

ตำแหน่ง APK ที่ build ได้ (แยกโฟลเดอร์ตาม flavor):

```
android/app/build/outputs/apk/cloud/debug/app-cloud-debug.apk         # ~9MB
android/app/build/outputs/apk/onDevice/debug/app-onDevice-debug.apk   # ~476MB (ฝังโมเดล whisper)
```

ติดตั้ง APK ที่ build ไว้แล้วโดยไม่ build ใหม่ (คนละ applicationId ติดตั้งคู่กันได้):

```bash
adb install -r app/build/outputs/apk/cloud/debug/app-cloud-debug.apk
adb install -r app/build/outputs/apk/onDevice/debug/app-onDevice-debug.apk
```

## เชื่อมแอพกับ backend (เลือก 1 ใน 3 ทาง)

รายละเอียดเต็ม + วิธีแก้ปัญหาดู [../docs/user-manual.html](../docs/user-manual.html) หัวข้อ 2.3

| ทาง | Base URL ในแอพ | ขั้นตอน |
|---|---|---|
| **USB + adb reverse** (แนะนำ เสถียรสุด) | `http://127.0.0.1:8000` (ค่า default — ไม่ต้องแก้) | เสียบ USB แล้วรัน `adb reverse tcp:8000 tcp:8000` |
| Wi-Fi วงเดียวกัน | `http://<IP-ของ-Mac>:8000` | หา IP ด้วย `ipconfig getifaddr en0` แล้วใส่ในหน้า Settings (⚙ มุมขวาบน) |
| Emulator | `http://127.0.0.1:8000` ผ่าน adb reverse (หรือ `http://10.0.2.2:8000`) | ใช้ได้ทันที |

## ปรับข้อความปุ่มไมค์

Label ใต้ปุ่มไมค์แยกไว้ใน `app/src/main/res/values/strings.xml` (`voice_button_label`, ค่า default `"Voice"`) — เปลี่ยน branding ต่อ project ได้โดยไม่แตะโค้ด Kotlin รวมถึงข้อความ hint (`voice_hint_idle` / `voice_hint_recording` / `voice_hint_sending`)

## โครงไฟล์ย่อ

```
app/src/main/java/com/trindev/voicemonitor/
├── MainActivity.kt
├── ui/         # MonitorApp, MonitorScreen (mock monitor 9 ปุ่ม), VoiceOverlay, Dialogs, theme/
├── net/        # VoiceApi (OkHttp multipart → /v1/command), Models (parse response ตาม contract)
├── voice/      # PttRecorder (push-to-talk), WavCodec (PCM → WAV 16kHz mono)
├── dispatch/   # CommandDispatcher (intent → กดปุ่ม, gate confirm ของ POWER_OFF)
├── state/      # MonitorViewModel
└── settings/   # SettingsStore (Base URL ฯลฯ)

app/src/test/java/com/trindev/voicemonitor/   # unit tests 29 เคส
app/src/main/res/xml/network_security_config.xml   # อนุญาต cleartext HTTP ไป backend dev
```
