# CLAUDE.md — กติกากลางของโปรเจค Voice-to-Button MVP

Agent ทุกตัวต้องอ่านไฟล์นี้ก่อนเริ่มงานทุกครั้ง

## ภาพรวมโปรเจค

- ผู้ใช้พูดคำสั่งภาษาไทย → backend `voice-api` (Docker บน OrbStack, FastAPI + Whisper CPU) ถอดเสียงและคาดเดา intent จาก command registry (`backend/intents.yaml`) → แอพ Android (Kotlin + Jetpack Compose) กดปุ่มตามคำสั่งจริง เช่น "วัดความดันผู้ใหญ่" → `START_BP_ADULT` → ปุ่ม Start BP Adult ถูกกด
- Target app = **mock UI ของแอพ Patient Vital Signs Monitor** (ดู `docs/adr/0004-target-app-patient-monitor.md` + รูป `docs/android-ui-ref/S__35872773.jpg`) — 9 intents: BP 4 โหมด, Cuff Size, RR/EKG/O2S, POWER_OFF; MVP เพื่อ demo feasibility ไม่ใช่ clinical use
- เป้าหมาย: พิสูจน์ end-to-end voice → STT → intent → button press ให้ stakeholder ดูใน Demo Day ศุกร์ 2026-08-14 (timeline 4 สัปดาห์ ดู docs/project-plan.md)
- Backend เป็น single container `voice-api` port 8000, มี internal seams (`app/stt/`, `app/intent/`) แยกเป็น service ทีหลังได้โดยไม่ rewrite; Android app อยู่นอก Docker

## ภาษา

- เอกสารสำหรับคน (docs/, README, รายงาน) = **ภาษาไทย** (ศัพท์เทคนิคทับศัพท์อังกฤษได้)
- โค้ด / comment / commit message = **ภาษาอังกฤษ**

## คำสั่งที่ใช้บ่อย (รันจาก root ของ repo)

| คำสั่ง | ทำอะไร |
|---|---|
| `make up` | start stack ด้วย whisper engine จริง |
| `make up-stub` | start stack ด้วย `STT_ENGINE=stub` (walking skeleton / CI) |
| `make down` | หยุด stack |
| `make test` | pytest ใน container |
| `make smoke` | รัน `scripts/smoke.sh` (go/no-go E2E เร็ว) |
| `make bench` | วัด latency ต่อ fixture |
| `make eval` | วัด intent accuracy ต่อ corpus (Sprint 2) |
| `make demo` | go/no-go ก่อนขึ้นเวที: up + healthz + golden smoke |
| `scripts/mic-test.sh [วินาที]` | อัดเสียงจากไมค์ Mac แล้วยิงเข้า `/v1/command` (ต้อง `brew install sox`) |
| `cd android && ./gradlew assembleDebug` | build APK debug แบบ headless (ต้อง JDK 17 + Android SDK + `android/local.properties`) |

## เอกสารหลัก (source of truth)

- `docs/architecture.md` — สถาปัตยกรรม, module seams, STT config
- `docs/project-plan.md` — timeline 4 sprint, gate ของแต่ละ sprint, ความเสี่ยง
- `docs/api-contract.md` — **API contract v1 คือ source of truth** ของทุกฝ่าย
- `docs/git-workflow.md` — git workflow ฉบับเต็ม (มีอยู่แล้ว ห้ามเขียนทับ)
- `docs/user-manual.html` — คู่มือผู้ใช้ภาษาไทย (มี screenshot + หมวด config)

## Git workflow (ย่อ — ฉบับเต็มดู docs/git-workflow.md)

1. แตก feature branch จาก `main` รูปแบบ `feature/<area>-<desc>` โดย area ∈ be/fe/qa/docs/infra (เช่น `feature/be-intent-fuzzy-matcher`)
2. commit แบบ Conventional Commits (subject ภาษาอังกฤษ เช่น `feat(intent): add particle stripping`)
3. เปิด PR → ผ่าน review โดย qa → **tech lead เป็นผู้ merge เท่านั้น** (squash merge)
4. ห้าม push ตรงเข้า `main`, ห้าม agent ใด merge เอง

## Definition of Done (ครบทั้ง 4 ข้อจึงถือว่าเสร็จ)

1. build + run ผ่านใน Docker
2. มี test ครอบงานที่ทำ
3. ผ่าน review
4. เอกสารที่เกี่ยวข้องอัพเดตแล้ว

## หลักการ never-guess-press

ถ้า confidence ต่ำกว่า threshold ต้องตอบ `intent=UNKNOWN` + `action={"type":"NONE","target":null}` และแอพแจ้ง "ไม่เข้าใจคำสั่ง" — **ห้ามเดามั่วแล้วกดผิดปุ่มเด็ดขาด** กดผิดแย่กว่าไม่กด ทุกการเปลี่ยน matcher/threshold/phrases ต้องคำนึงถึงหลักนี้ก่อน (รวมกติกา single-token gating: คำโดดพยางค์เดียว/คำกว้าง ห้ามเป็น exact phrase; extendable-stem guard: phrase ที่เป็น prefix ของ phrase ยาวกว่าใน intent อื่น ถ้า input มี residue ไม่รู้จักต่อท้าย → `UNKNOWN` ดู ADR-0003; และ STT segment gate: ทิ้ง segment ที่เข้าข่าย hallucination ก่อนถึง matcher ดู ADR-0002 addendum)

กติกา safety เพิ่มเติม (บริบทการแพทย์ — ดู ADR-0004):
- phrase กำกวมทางการแพทย์ เช่น "วัดความดันเด็ก" (Teen หรือ Infant? แรงบีบ cuff ต่างกัน) **ห้าม**ใส่ใน `intents.yaml` — ต้องตกเป็น `UNKNOWN` ให้แอพถามผู้ใช้ระบุ
- intent ที่ `action.confirm=true` (เช่น `POWER_OFF`) **ห้ามแอพ execute โดยไม่มี confirmation dialog** เด็ดขาด

## API contract คือ source of truth

- ชื่อ endpoint, field, response shape ต้องตรง `docs/api-contract.md` เป๊ะทุกตัวอักษร
- **ห้ามเปลี่ยน/เพิ่ม/ลบ field ใดๆ โดยไม่แก้ contract ก่อน และต้องแจ้ง sa** — sa เป็นเจ้าของ contract
- fe และ be พัฒนาแยกกันโดยยึด contract เป็นสัญญากลาง

## Scope rule (PM ถือ)

ฟีเจอร์ใหม่ใดๆ ต้องระบุว่าไป**แทนที่**งาน MVP ชิ้นไหน — ไม่มีการ "เพิ่มเฉยๆ" สิ่งที่ตัดออกจาก MVP แล้ว (AccessibilityService, wake word, streaming STT, LLM NLU ฯลฯ) อยู่ใน roadmap ห้ามหยิบกลับมาเอง

## ข้อจำกัดสำคัญ

- **AI agent ห้ามคลิก GUI installer** — งานติดตั้ง environment (Android Studio, SDK, อุปกรณ์จริง) เป็นของ human tech lead หลังติดตั้งแล้ว build ทั้งหมดใช้ Gradle CLI headless
- ห้าม commit model weights ลง git (weights อยู่ใน named volume `models` mount ที่ `/models`, `HF_HOME=/models`)
