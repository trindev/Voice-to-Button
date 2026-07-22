# Voice-to-Button

**Voice-to-Button** คือ MVP ที่พิสูจน์ end-to-end ว่า: ผู้ใช้พูดคำสั่งภาษาไทย → AI ถอดเสียง (STT ด้วย faster-whisper บน CPU) → คาดเดาเจตนา (intent inference) เทียบกับ command registry → แอพ Android กดปุ่มตามคำสั่งจริงบนหน้าจอ. Backend ทั้งหมดรันใน Docker container เดียว (`voice-api`) บน OrbStack (Apple Silicon, CPU-only) และตัว Docker backend เองก็เป็นส่วนหนึ่งของสิ่งที่ demo ให้ stakeholder ดู. หลักการสำคัญคือ **"never guess-press"** — ถ้า confidence ต่ำกว่า threshold ระบบจะตอบ `UNKNOWN` และแอพแจ้ง "ไม่เข้าใจคำสั่ง" ไม่มีการเดามั่วแล้วกดผิดปุ่มเด็ดขาด.

## Target app: Patient Vital Signs Monitor

แอพเป้าหมายคือ **แอพ monitor สัญญาณชีพบนแท็บเล็ต Android** (ผลิตภัณฑ์จริงของทีม) — use case: บุคลากรการแพทย์ที่มือไม่ว่าง (ใส่ถุงมือ/ทำหัตถการ) สั่งเครื่องด้วยเสียงภาษาไทย เช่น **"วัดความดันผู้ใหญ่"** → ปุ่ม Start BP Adult ถูกกด, **"เปิดอีเคจี"** → EKG ON, **"ปิดเครื่อง"** → ขึ้น dialog ยืนยันก่อน (ปุ่มอันตรายห้ามกดทันที). แอพใน MVP นี้เป็น **mock UI เลียนแบบหน้าจอ monitor** (waveform placeholder, ค่า vital ว่าง) — ภาพหน้าจอเครื่องจริงอยู่ที่ [docs/android-ui-ref/S__35872773.jpg](docs/android-ui-ref/S__35872773.jpg) และการตัดสินใจ/ชุดคำสั่ง 9 intents อยู่ใน [ADR-0004](docs/adr/0004-target-app-patient-monitor.md).

คำสั่งกำกวมทางการแพทย์ เช่น "วัดความดันเด็ก" (วัยรุ่นหรือทารก? — แรงบีบ cuff ต่างกัน) ระบบจะ**ไม่เดา**: ตอบ `UNKNOWN` แล้วแอพถามให้ระบุ.

> **Disclaimer:** MVP นี้เพื่อ demo feasibility เท่านั้น **ยังไม่ใช่การใช้งานทางคลินิก (not for clinical use)** — post-MVP จึงค่อย integrate เข้าแอพ monitor จริงเป็น voice module/SDK.

## Architecture

```mermaid
flowchart LR
    subgraph Android["Android app (Kotlin + Compose)"]
        PTT["Push-to-talk<br/>AudioRecord 16kHz → WAV"]
        CD["CommandDispatcher<br/>→ กดปุ่มบนหน้าจอ"]
    end
    subgraph Docker["OrbStack / Docker — voice-api :8000"]
        API["FastAPI"]
        STT["app/stt/<br/>WhisperEngine | StubEngine"]
        INT["app/intent/<br/>PyThaiNLP + RapidFuzz"]
        REG[("intents.yaml<br/>hot-reload")]
    end
    PTT -- "POST /v1/command (WAV)" --> API
    API --> STT --> INT
    INT --> REG
    API -- "JSON: transcript + intent + action + confidence" --> CD
```

## Quickstart

**Prerequisites**
- [OrbStack](https://orbstack.dev/) + Docker (รัน backend)
- Android Studio (สำหรับ build แอพ — ดู [android/README.md](android/README.md))
- มือถือ Android จริง (minSdk 26) หรือ emulator

**ขั้นตอน**

```bash
# 1. รัน backend ในโหมด stub (ไม่ต้องโหลดโมเดล — เร็ว เหมาะกับ dev/CI)
make up-stub

# 2. รัน smoke test — เช็ค healthz, /v1/command/text, /v1/command
make smoke

# 3. build + ติดตั้งแอพ Android จากโค้ดใน repo (ต้อง JDK 17 + Android SDK — ดู android/README.md)
cd android && ./gradlew installDebug

# 4. ต่อมือถือ/emulator — เลือก network path ใดก็ได้ (รายละเอียดใน docs/android-app-spec.md):
#    (1) Wi-Fi วงเดียวกัน → ตั้ง Base URL ในแอพเป็น http://<IP ของ Mac>:8000
#    (2) USB → adb reverse tcp:8000 tcp:8000 → Base URL = http://127.0.0.1:8000
#    (3) emulator → Base URL = http://10.0.2.2:8000

# 5. (ทางเลือก) ทดสอบเสียงจริงจากไมค์ Mac โดยไม่ต้องใช้มือถือ (ต้อง brew install sox)
scripts/mic-test.sh
```

โหมด STT จริงใช้ `make up` (โหลดโมเดล whisper ครั้งแรกใช้เวลา — รอ `warm: true` จาก `GET /v1/healthz`).

## Make targets

| Target | ทำอะไร |
|---|---|
| `make up` | รัน `voice-api` ด้วย whisper engine (STT จริง) |
| `make up-stub` | รันด้วย `STT_ENGINE=stub` — canned transcript สำหรับ dev/CI |
| `make down` | หยุดและลบ container |
| `make logs` | ดู log ของ `voice-api` |
| `make build` | build Docker image |
| `make test` | รัน pytest ใน container |
| `make smoke` | รัน `scripts/smoke.sh` — E2E smoke test ต่อ API |
| `make bench` | วัด latency ต่อ fixture (Sprint 2) |
| `make eval` | วัด intent accuracy ต่อ corpus เสียงไทย (Sprint 2) |
| `make demo` | go/no-go check ก่อนขึ้นเวที: up + healthz + golden smoke |

## โครงสร้าง repo

```
.
├── README.md               # ไฟล์นี้
├── docker-compose.yml      # service voice-api (port 8000, volume models)
├── Makefile                # ทุก target ข้างบน
├── backend/                # FastAPI app
│   ├── app/
│   │   ├── stt/            # SttEngine: WhisperEngine / StubEngine
│   │   └── intent/         # IntentMatcher (rule-based + fuzzy)
│   ├── intents.yaml        # command registry (bind-mount, hot-reload)
│   └── tests/              # pytest: intent matcher + API (stub mode)
├── scripts/                # smoke.sh, mic-test.sh, make_fixture.py, convert_model.py,
│                           #   compile_intents.py + fetch-ondevice-assets.sh (on-device flavor)
├── android/                # แอพ Android (Kotlin + Compose) — โปรเจคเต็ม build ได้ด้วย Gradle CLI
│   └── README.md           # วิธี setup + build
└── docs/                   # เอกสารทั้งหมด
```

## เอกสาร

- [docs/system-design.html](docs/system-design.html) · [.md](docs/system-design.md) — **เอกสารออกแบบระบบ + คู่มือ (วิชาการ)**: การเชื่อมต่อกับ AI, ไดอะแกรม, safety, สองโหมด cloud/on-device
- [docs/android-app-spec.md](docs/android-app-spec.md) — สเปคแอพ Android ฉบับเต็ม (UI, audio, network, dispatcher)
- [docs/android-ondevice.md](docs/android-ondevice.md) — แอพเวอร์ชันออฟไลน์ (flavor `onDevice`, on-device single APK — ไม่ต้องมี backend)
- [docs/command-config.md](docs/command-config.md) — วิธีตั้งค่าคำสั่งเสียงให้ตรงกับปุ่ม/พื้นที่ (ตั้งในแอพเอง หรือแก้ `intents.yaml` ระดับระบบ)
- [docs/adr/0004-target-app-patient-monitor.md](docs/adr/0004-target-app-patient-monitor.md) — target app = Patient Monitor, ชุดคำสั่ง 9 intents, กติกา safety
- [docs/adr/0005-on-device-single-apk.md](docs/adr/0005-on-device-single-apk.md) — ADR: on-device single-APK flavor (offline whisper + Kotlin matcher)
- [docs/adr/0006-in-app-custom-command-mapping.md](docs/adr/0006-in-app-custom-command-mapping.md) — ADR: ตั้งค่าคำสั่งเสียงในแอพ (exact-match alias + วาดพื้นที่/gesture injection)
- [docs/git-workflow.md](docs/git-workflow.md) — กติกา git: trunk-based + PR, Conventional Commits, squash merge
- [docs/android-ui-ref/](docs/android-ui-ref/) — ภาพอ้างอิง UI จากอุปกรณ์จริง (หน้าจอ Patient Monitor)
- [docs/user-manual.html](docs/user-manual.html) — คู่มือผู้ใช้ (ไทย, มี screenshot + หมวด config)
- [docs/status/2026-07-17-next-team-plan.md](docs/status/2026-07-17-next-team-plan.md) — แผนงานทีมถัดไป
- [android/README.md](android/README.md) — setup เครื่อง dev สำหรับ build แอพ

## สถานะโปรเจค

**Sprint 0 เสร็จแล้ว และงานหลักของ Sprint 1 (แอพ Android + APK + E2E บน emulator กับ whisper จริง) เสร็จก่อนกำหนดตั้งแต่ 17 ก.ค. 2026.** เหลือ E2E บนอุปกรณ์จริงครบ 3 network paths เป็น gate G1. แผนงานทีมถัดไปดู [docs/status/2026-07-17-next-team-plan.md](docs/status/2026-07-17-next-team-plan.md). Demo Day วันศุกร์ที่ **14 ส.ค. 2026**.

นอกจากเวอร์ชันหลัก (flavor `cloud` ที่ต้องมี backend) ตอนนี้มี **แอพเวอร์ชันออฟไลน์ (on-device single APK, flavor `onDevice`)** ที่รัน whisper + intent matcher ในเครื่องล้วน ไม่ต้องมี backend/เน็ต — พิสูจน์ feasibility ออฟไลน์ได้จริง (build จากโค้ดชุดเดียวกัน, ติดตั้งคู่กับ cloud ได้; รายละเอียด + ข้อจำกัดความแม่น STT บนเครื่องดู [docs/android-ondevice.md](docs/android-ondevice.md)).

| Sprint | ช่วง | เป้าหมาย |
|---|---|---|
| 1 | 20–24 ก.ค. | Walking skeleton: stub STT + แอพอัด/ส่งเสียง + ปุ่มถูกกดจริง |
| 2 | 27 ก.ค.–31 ก.ค. | Whisper จริง + benchmark model + intent accuracy ≥85% |
| 3 | 3–7 ส.ค. | Hardening + demo UX (health chip, replay, hot-reload) |
| 4 | 10–14 ส.ค. | Freeze, ซ้อม demo, tag `v1.0.0-mvp`, Demo Day |
