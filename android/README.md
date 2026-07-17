# Android app — Voice-to-Button

แอพ Android (Kotlin 2.x + Jetpack Compose, single activity, minSdk 26 / targetSdk 35) ที่อัดเสียงแบบ push-to-talk ส่งไป `voice-api` แล้วกดปุ่มบนหน้าจอตาม action ที่ backend ตอบกลับ. สเปคฉบับเต็มอยู่ที่ [../docs/android-app-spec.md](../docs/android-app-spec.md) — เอกสารนี้ว่าด้วย environment setup และขั้นตอน scaffold เท่านั้น.

## Prerequisites

| อะไร | สถานะบนเครื่อง dev | หมายเหตุ |
|---|---|---|
| Android Studio (ตัวล่าสุด) | **ยังไม่มี — human ต้องติดตั้งวันแรกของ Sprint 1** | AI agent คลิก GUI installer ไม่ได้ |
| JDK | ยังไม่มี — **ไม่ต้องติดตั้งเอง** | Android Studio bundle JDK มาให้ (JetBrains Runtime), Gradle จะใช้ตัวนั้น |
| Android SDK + platform-tools | ติดตั้งผ่าน Android Studio SDK Manager | targetSdk 35 |
| `adb` | **มีแล้ว** บนเครื่องนี้ | ใช้สำหรับ install/debug และ `adb reverse` |
| อุปกรณ์ Android จริง (minSdk 26+) | human จัดหา + เปิด USB debugging | emulator ใช้แทนได้ระหว่าง dev |

## ขั้นตอน scaffold โปรเจค (Sprint 1)

งานของ **human tech lead** (ครั้งเดียว):

1. ติดตั้ง Android Studio ตัวล่าสุด → เปิดครั้งแรกให้ wizard โหลด SDK, platform-tools, build-tools.
2. New Project → **Empty Activity (Compose)** → ตั้งค่า:
   - Name: `Voice-to-Button`, package: ตามที่ทีมตกลง (เช่น `com.trindev.voicetobutton`)
   - Minimum SDK: **API 26**, Build configuration: Kotlin DSL (`build.gradle.kts`)
   - Save location: โฟลเดอร์ `android/` ของ repo นี้ (ให้ไฟล์ Gradle อยู่ใต้ `android/` ตรงๆ)
3. เปิด Settings ของอุปกรณ์จริง → Developer options → USB debugging → เสียบ USB → ยืนยัน `adb devices` เห็นเครื่อง.
4. Build + run จาก Studio หนึ่งครั้งเพื่อยืนยันว่า toolchain ครบ — หลังจากนั้นไม่จำเป็นต้องเปิด Studio อีก.

งานของ **fe agent** (หลัง scaffold):

- เขียนโค้ดตามสเปคใน [../docs/android-app-spec.md](../docs/android-app-spec.md) — screen, PTT, OkHttp client, CommandDispatcher, permissions, networkSecurityConfig.
- ทุก build/test หลังจากนี้ทำแบบ **headless ผ่าน Gradle CLI** — ไม่ต้องพึ่ง GUI.

## Build ด้วย Gradle CLI (headless)

รันจากโฟลเดอร์ `android/` (Gradle wrapper ถูกสร้างมากับ scaffold; ชี้ JDK ของ Studio ถ้า shell ยังไม่เห็น Java):

```bash
# macOS: JDK ที่ bundle มากับ Android Studio
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew assembleDebug          # build APK → app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # build + install ลงอุปกรณ์/emulator ที่ต่ออยู่
./gradlew testDebugUnitTest      # unit tests
./gradlew lint                   # Android lint
```

เชื่อมมือถือกับ backend ผ่าน USB (ทางสำรองหลักของ demo):

```bash
adb reverse tcp:8000 tcp:8000    # แล้วตั้ง Base URL ในแอพเป็น http://127.0.0.1:8000
```

Network paths ทั้ง 3 แบบ (Wi-Fi / USB reverse / emulator) อธิบายละเอียดในสเปค.
