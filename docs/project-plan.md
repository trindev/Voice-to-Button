# Project Plan — Voice-to-Button MVP

> จัดทำโดย: pm | อ้างอิง: DECISION RECORD (tech lead, 2026-07-17) | อัพเดตล่าสุด: 2026-07-17

---

## 1. เป้าหมาย MVP

พิสูจน์ end-to-end ว่า: **ผู้ใช้พูดคำสั่งภาษาไทย → AI ถอดเสียง (STT) → คาดเดาเจตนา (intent inference) เทียบกับ command registry → แอพ Android กดปุ่มตามคำสั่งจริง** โดย backend ทำงานใน Docker บน OrbStack (Apple Silicon, CPU-only) และตัว Docker backend เป็นส่วนหนึ่งของสิ่งที่ demo ให้ stakeholder ดู

**Core principle: "never guess-press"** — ถ้า confidence ต่ำกว่า threshold ระบบต้องตอบ `UNKNOWN` และแอพแจ้ง "ไม่เข้าใจคำสั่ง" ห้ามเดามั่วแล้วกดผิดปุ่มเด็ดขาด

Target app: **mock UI ของแอพ Patient Vital Signs Monitor** (ผลิตภัณฑ์จริงของทีม — ดู [ADR-0004](adr/0004-target-app-patient-monitor.md) + ภาพอ้างอิง `docs/android-ui-ref/S__35872773.jpg`) — use case: บุคลากรการแพทย์มือไม่ว่างสั่งเครื่องด้วยเสียงภาษาไทย; MVP นี้เพื่อ demo feasibility เท่านั้น ยังไม่ใช่ clinical use

ขอบเขต MVP: 9 intents (`START_BP_ADULT`, `START_BP_ADULT_FAT`, `START_BP_TEEN`, `START_BP_INFANT`, `PRESS_CUFF_SIZE`, `TOGGLE_RR`, `TOGGLE_EKG`, `TOGGLE_O2S`, `POWER_OFF` ที่ต้อง confirm) + `UNKNOWN` ตาม `intents.yaml`

### Success criteria (ตัวเลขที่ต้องผ่าน)

| # | เกณฑ์ | ตัวชี้วัด | กำหนดวัด |
|---|-------|-----------|----------|
| S1 | Walking skeleton E2E | มือถือจริงอัดเสียง → POST ไป voice-api (stub STT) → ปุ่มถูกกดในแอพ สำเร็จ 1 รอบเต็ม | ศุกร์ 24 ก.ค. 2026 |
| S2 | Intent accuracy | `make eval` บน corpus เสียงไทย 50 utterances ≥ **85%** | ศุกร์ 31 ก.ค. 2026 (สิ้น Sprint 2) |
| S3 | Latency | E2E p50 ≤ **2.5 วินาที** (วัดด้วย `make bench` บนเครื่อง demo จริง) | ศุกร์ 31 ก.ค. 2026 เป็นต้นไป |
| S4 | Demo Day | demo 3 นาทีสำเร็จต่อหน้า stakeholder (มี backup ladder) | ศุกร์ 14 ส.ค. 2026 |

---

## 2. Timeline — 4 sprints (เริ่มจันทร์ 20 ก.ค. 2026)

```mermaid
gantt
    dateFormat YYYY-MM-DD
    title Voice-to-Button MVP — 4 Sprints
    section Sprint 1
    Walking skeleton E2E        :s1, 2026-07-20, 5d
    section Sprint 2
    Real STT + intent + eval    :s2, 2026-07-27, 5d
    section Sprint 3
    Hardening + demo UX         :s3, 2026-08-03, 5d
    section Sprint 4
    Freeze + rehearsal + Demo   :s4, 2026-08-10, 5d
```

| Sprint | วันที่ | ธีม | Gate ปิด sprint (ศุกร์) |
|--------|--------|-----|--------------------------|
| 1 | จ. 20 – ศ. 24 ก.ค. 2026 | Walking skeleton E2E: compose up (stub STT), Android app อัด+ส่งเสียง, ปุ่มถูกกดจาก canned intent | มือถือจริงกดปุ่มผ่าน backend stub ได้ |
| 2 | จ. 27 – ศ. 31 ก.ค. 2026 | ของจริง: whisper engine + Thonburian conversion, benchmark small vs medium, intent engine เต็ม, corpus 50 utterances | `make eval` ≥85% + `make bench` ตัดสิน model |
| 3 | จ. 3 – ศ. 7 ส.ค. 2026 | Hardening + demo UX: health chip, replay button, latency overlay, hot-reload registry, adb reverse, error UX | Regression ผ่าน + demo path ซ้อมครบ 3 ทาง |
| 4 | จ. 10 – ศ. 14 ส.ค. 2026 | Freeze: bugfix เท่านั้น, ซ้อม demo 3 รอบ, เอกสารครบ, tag `v1.0.0-mvp` | **Demo Day ศุกร์ 14 ส.ค. 2026** |

---

## 3. รายละเอียดงานต่อ sprint แยกตาม agent

### Sprint 1 (20–24 ก.ค.) — Walking skeleton

| Agent | งาน | Deliverable |
|-------|-----|-------------|
| pm | ตั้ง project plan, scope rule, ตาราง status รายวัน, ประสาน gate วันศุกร์ | `docs/project-plan.md`, `docs/status/` เริ่มทำงาน |
| sa | ยืนยัน API contract v1, โครง module seams (`app/stt/`, `app/intent/`), ADR สถาปัตยกรรม single-container | ADR + contract spec ที่ทุกฝ่าย sign-off |
| be | Scaffold voice-api (FastAPI + Uvicorn, port 8000), `StubEngine`, `GET /v1/healthz`, `POST /v1/command`, `POST /v1/command/text`, docker-compose + Makefile (`up`, `up-stub`, `down`, `logs`, `build`, `test`, `smoke`), `scripts/smoke.sh` + `scripts/make_fixture.py` ✅ เสร็จก่อนกำหนด 17 ก.ค. | `make up-stub` + `make smoke` ผ่าน |
| fe | (หลัง human ติดตั้ง Android Studio วันแรก) scaffold Android app Kotlin + Compose, push-to-talk (AudioRecord 16kHz mono PCM16), ห่อ WAV client-side, POST multipart ด้วย OkHttp, **หน้า mock UI Patient Monitor** (คอลัมน์ปุ่ม Start BP x4 / Cuff Size / RR / EKG / O2S / OFF, waveform placeholder, ช่องค่า vital ว่าง — ตาม ADR-0004) + CommandDispatcher, Settings base URL ✅ เสร็จก่อนกำหนด 17 ก.ค. (PR #1 — E2E บน emulator กับ whisper จริงแล้ว) | APK ที่อัด+ส่ง+กดปุ่มได้กับ stub |
| qa | Review PR ทุกตัว, ตั้ง pytest baseline (intent matcher table + API tests ใน stub mode) ✅ เสร็จก่อนกำหนด 17 ก.ค., เช็ค Definition of Done | Test suite รันผ่านใน container |
| tester | ทดสอบ E2E บนมือถือจริง ทั้ง 3 network paths (Wi-Fi เดียวกัน / `adb reverse` / emulator 10.0.2.2) | รายงานผล walking skeleton บนอุปกรณ์จริง |
| doc-writer | README (setup, `make` targets, medium ต้องการ RAM ~6GB), บันทึก API contract เป็นเอกสาร ✅ เสร็จก่อนกำหนด 17 ก.ค. | README + `docs/api-contract.md` |

> **Re-scope (17 ก.ค. 2026):** งานพัฒนาของ Sprint 1 เสร็จก่อนกำหนดแล้วตั้งแต่ 17 ก.ค. (PR #1–#5 merge เข้า main) — โฟกัสที่เหลือของ Sprint 1 คือ **ทดสอบ E2E บนอุปกรณ์จริงให้ครบ 3 network paths** (แถว tester) เพื่อผ่าน Gate G1 วันศุกร์ 24 ก.ค.

### Sprint 2 (27–31 ก.ค.) — ของจริง

| Agent | งาน | Deliverable |
|-------|-----|-------------|
| pm | คุม eval gate ≥85%, ตัดสิน scope trade-off ถ้า accuracy ไม่ถึง, รายงาน stakeholder | Go/no-go report Gate G2 |
| sa | Review implementation ให้ตรง seams, ADR การเลือก model (small vs medium vs Thonburian) จากผล bench | ADR model selection |
| be | `WhisperEngine` (faster-whisper/CTranslate2 int8, CPU) ✅ เสร็จก่อนกำหนด 17 ก.ค. (ทดสอบเสียงจริงแล้ว), `scripts/convert_model.py` (Thonburian → CT2), decode params ตามสเปค, intent engine เต็ม (PyThaiNLP normalize + strip particles + newmm + exact containment longest-match-wins + RapidFuzz hybrid ≥82/gated+10 + single-token gating) + hot-reload `intents.yaml` ด้วย mtime check (ทน registry พัง) ✅ เสร็จก่อนกำหนด 17 ก.ค., `make bench` + `make eval` | Whisper ทำงานจริง + eval pipeline |
| fe | ขัดเกลา recording UX, แถบแสดง transcript/intent/confidence/latency, จัดการ error 400/503/timeout | แอพเชื่อม whisper จริงได้ |
| qa | ขยาย unit tests ครอบ normalize/particle/fuzzy/UNKNOWN/single-token gating, review ผล eval, regression กับ stub ใน CI | Test coverage ครบตามสเปค |
| tester | อัด corpus เสียงไทย **50 utterances หลายผู้พูด — ใช้วลีการแพทย์ของชุดคำสั่ง monitor** (วัดความดันแต่ละโหมด, คัฟ, อีเคจี, อาร์อาร์, โอทูเอส, ปิดเครื่อง + เคสกำกวม "วัดความดันเด็ก"), อัด golden WAV สำหรับ replay button, รัน `make bench` + `make eval` บนเครื่อง demo จริง | Corpus + ผล bench/eval |
| doc-writer | เอกสาร STT config (env vars, model options), วิธีเพิ่ม intent ใน `intents.yaml`, วิธีรัน bench/eval | `docs/stt-config.md`, `docs/registry-guide.md` |

### Sprint 3 (3–7 ส.ค.) — Hardening + demo UX

| Agent | งาน | Deliverable |
|-------|-----|-------------|
| pm | Freeze scope เข้ม (scope rule บังคับใช้เต็ม), เตรียมโครง demo วันศุกร์ที่ 14, ติดตาม bug list | Bug triage + demo readiness report |
| sa | Review ความพร้อม architecture สำหรับ demo (talking points + slide architecture), roadmap slide (AccessibilityService, LLM NLU) | Architecture slide |
| be | Hot-reload registry เสถียร, error responses สุภาพครบ (400/503), `make demo` target (up + healthz + golden smoke), performance tuning ถ้า p50 > 2.5s | `make demo` ทำงานเป็น go/no-go จริง |
| fe | Health chip (poll `GET /v1/healthz` ทุก 10s เขียว/แดง), ปุ่ม Replay (golden WAV ใน assets), latency overlay, pressed animation 400ms, error UX "ไม่เข้าใจคำสั่ง" + UX ถามให้ระบุเมื่อคำสั่งกำกวม, **confirmation dialog สำหรับ action ที่ `confirm=true` (POWER_OFF)** | แอพ feature-complete |
| qa | Regression suite เต็ม, review demo-critical paths, เช็ค never-guess-press กับ utterance หลอกๆ | Regression report |
| tester | ทดสอบ noise/ระยะห่าง/หลายผู้พูด, ซ้อม network ทั้ง 3 paths รวม `adb reverse`, ทดสอบ kill/restart backend (chip แดง → เขียว) | Field test report |
| doc-writer | ร่าง `docs/demo-script.md` ฉบับสมบูรณ์, troubleshooting guide | Demo script + troubleshooting |

### Sprint 4 (10–14 ส.ค.) — Freeze + Demo Day

| Agent | งาน | Deliverable |
|-------|-----|-------------|
| pm | คุม freeze (bugfix เท่านั้น), นัดซ้อม demo 3 รอบ (จ./พ./พฤ.), go/no-go สุดท้าย, จัด Demo Day | Demo Day สำเร็จ |
| sa | Standby review bugfix, ยืนยัน tag `v1.0.0-mvp` ตรง contract | Sign-off release |
| be | Bugfix เท่านั้น, ยืนยัน `make demo` ผ่านทุกวัน | Backend frozen + green |
| fe | Bugfix เท่านั้น, ยืนยัน golden WAV replay ทำงาน, build APK release | APK สุดท้าย |
| qa | Smoke ทุกวัน, gate ทุก bugfix PR, ยืนยัน Definition of Done ทั้ง repo | Final QA sign-off |
| tester | ร่วมซ้อม demo 3 รอบบนอุปกรณ์+เครือข่ายจริงของวันงาน, รันตาม backup ladder ทุกขั้น, อัดวิดีโอ backup | วิดีโอ backup + rehearsal log |
| doc-writer | เอกสารครบทุกไฟล์, final pass demo script, release notes ของ `v1.0.0-mvp` | เอกสารสมบูรณ์ |

---

## 4. Milestone gates (go/no-go)

| Gate | วันที่ | เกณฑ์ผ่าน (วัดเป็นตัวเลข) | ถ้าไม่ผ่าน (no-go action) |
|------|--------|---------------------------|----------------------------|
| **G1 — Walking skeleton** | ศ. 24 ก.ค. | มือถือจริง: อัดเสียง → `POST /v1/command` (stub) → ปุ่ม Start BP Adult ถูกกด สำเร็จ ≥1 รอบเต็ม + `make smoke` ผ่าน | หยุดงานฟีเจอร์ทั้งหมด ทั้งทีมรุม unblock E2E ก่อน — ห้ามเริ่ม Sprint 2 จนกว่า skeleton ผ่าน |
| **G2 — Accuracy + model** | ศ. 31 ก.ค. | `make eval` ≥ **85%** intent accuracy บน corpus 50 utterances + `make bench` ตัดสิน model (small/medium/Thonburian) โดย E2E p50 ≤ **2.5s** | ลด scope intent/phrases, เพิ่ม phrases ใน registry, ปรับ fuzzy_threshold — ห้ามเพิ่มฟีเจอร์ใหม่จนกว่าผ่าน |
| **G3 — Demo-ready** | ศ. 7 ส.ค. | Demo script ซ้อมผ่านครบ 7 beats + network 3 paths ใช้ได้จริง + regression ผ่าน 100% + health chip/replay/hot-reload/confirmation dialog ทำงาน | ตัด beat ที่เสี่ยงออกจาก demo (เช่น ส่วน hot-reload ใน beat 6) แล้ว lock script ที่เหลือ |
| **G4 — Stage go/no-go** | ศ. 14 ส.ค. (10 นาทีก่อนขึ้นเวที) | `make demo` ผ่าน (up + healthz warm + golden smoke) | ไต่ backup ladder: replay button → `adb reverse` → วิดีโอที่อัดไว้ |

---

## 5. Risk register

| # | ความเสี่ยง | ผลกระทบ | Mitigation | Owner |
|---|------------|---------|------------|-------|
| R1 | Thai STT accuracy ต่ำ | Intent ผิด/UNKNOWN บ่อย demo ล้ม | Thonburian fine-tune + `initial_prompt` biasing + eval gate ≥85% ที่ Sprint 2 + fuzzy matcher ดูดซับ near-miss | be (technical), tester (วัดผล) |
| R2 | Latency บน CPU สูง | ผู้ชมรอนาน ประสบการณ์แย่ | small int8 เป็น default (~1–1.5s STT), medium เป็น opt-in, `make bench` บนเครื่องจริง Sprint 2, target E2E p50 ≤2.5s | be |
| R3 | Network มือถือ↔OrbStack ล่มวันเดโม่ | Demo สดพัง | ซ้อมครบ 3 paths, `adb reverse` เป็น first-class backup, health chip เตือนล่วงหน้า, backup ladder ถึงวิดีโอ | tester (ซ้อม), pm (ladder) |
| R4 | ~~Android env setup ช้า (เครื่อง dev ไม่มี JDK)~~ **Resolved 2026-07-17** | Sprint 1 fe เริ่มไม่ได้ | ปิดแล้ว: toolchain ติดตั้งผ่าน brew เรียบร้อย (openjdk@17 + android-commandlinetools) — build headless ด้วย Gradle CLI ผ่านแล้ว (APK debug build ได้จริง) | human tech lead |
| R5 | Scope creep | งาน MVP ไม่เสร็จทัน 14 ส.ค. | Walking-skeleton gate วันศุกร์แรก + scope rule (ข้อ 6) บังคับใช้ทุก request | pm |

---

## 6. กติกา scope (PM ถือกฎนี้)

> **ฟีเจอร์ใหม่ใดๆ ต้องระบุว่าไปแทนที่งาน MVP ชิ้นไหน** — ไม่มีข้อยกเว้น

ขั้นตอน:
1. ผู้เสนอเขียน 1 ย่อหน้า: ฟีเจอร์อะไร + จะ**ถอดงานชิ้นไหนออก**เพื่อแลก (ระบุชื่องานใน sprint backlog ชัดเจน)
2. pm ตัดสินภายใน 1 วันทำการ โดยเทียบกับ success criteria S1–S4 — ถ้ากระทบ gate ใดๆ = ปฏิเสธโดยอัตโนมัติ
3. Sprint 4 = freeze สนิท: รับเฉพาะ bugfix เท่านั้น ไม่มีการแลกใดๆ
4. ของที่ตัดออกทั้งหมดบันทึกลง roadmap (AccessibilityService, wake word, streaming STT, on-device SpeechRecognizer, embedding/LLM NLU, multi-language, auth/TLS, cloud deploy, OpenAPI codegen) — ไม่หายไปไหน แค่ไม่อยู่ใน MVP

---

## 7. พิธีการทีม (ceremonies)

| พิธีการ | เมื่อไหร่ | รูปแบบ |
|---------|-----------|--------|
| **Daily update** | ทุกวันทำการ | แต่ละ agent เขียนอัพเดตสั้น (ทำอะไรเสร็จ / ทำอะไรต่อ / ติดอะไร — ไม่เกิน 3 bullet ต่อ agent) ลงไฟล์ `docs/status/YYYY-MM-DD.md`; pm รวบและ escalate blocker |
| **Sprint review** | ศุกร์ปิด sprint (24 ก.ค., 31 ก.ค., 7 ส.ค., 14 ส.ค.) | Demo ของจริงเทียบกับ gate ประจำ sprint → pm บันทึกผล go/no-go ลง `docs/status/` + tag ปิด sprint |
| **Retro** | ศุกร์หลัง sprint review | สั้น 15 นาที: อะไร work / อะไรไม่ work / ปรับอะไร 1 อย่างใน sprint หน้า — บันทึกท้ายไฟล์ status วันนั้น |

**Definition of Done (ทุกงาน):** build+run ผ่านใน Docker, มี test, ผ่าน review, เอกสารอัพเดต

**Git:** trunk-based + PR (ดู `docs/git-workflow.md`), Conventional Commits (subject อังกฤษ), squash merge, tag ปิด sprint — tech lead (มนุษย์ + Claude หลัก) เป็นผู้ merge เข้า main
