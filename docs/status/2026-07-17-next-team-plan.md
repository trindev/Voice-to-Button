# แผนงานสำหรับทีมถัดไป — ณ 17 ก.ค. 2026 (ค่ำ)

> เอกสารส่งต่องานฉบับสมบูรณ์ อ่านคู่กับ `docs/project-plan.md` (timeline เต็ม) และ `CLAUDE.md` (กติกากลาง)
> ประวัติการตัดสินใจทั้งหมดอยู่ใน `docs/adr/0001–0004` + PR #1–#5 บน GitHub

## 1. สถานะปัจจุบัน — อะไรเสร็จแล้วบ้าง

โปรเจคเดินหน้า**เร็วกว่าแผนมาก**: Sprint 0 เสร็จครบ และงานหลักของ Sprint 1 (แอพ Android + E2E) เสร็จไปแล้วตั้งแต่วันแรก

| ส่วน | สถานะ | หลักฐาน |
|---|---|---|
| Backend `voice-api` (FastAPI + faster-whisper + Thai intent matcher) | ✅ เสร็จ ใช้งานได้จริง | 98 pytest เขียวใน Docker, `make smoke` ผ่าน |
| ชุดคำสั่ง 9 intents ของ Patient Monitor + synonyms | ✅ | `backend/intents.yaml` (hot-reload) |
| Safety: never-guess-press | ✅ 3 ชั้น | extendable-stem guard (ADR-0003), anti-hallucination gate (ADR-0002 addendum), confirm dialog สำหรับ POWER_OFF |
| แอพ Android (Kotlin 2.1 + Compose, mock UI ตามเครื่องจริง) | ✅ build + ทดสอบแล้ว | `./gradlew assembleDebug` เขียว, 29 unit tests, E2E บน emulator กับ whisper จริง |
| APK | ✅ | `android/app/build/outputs/apk/debug/app-debug.apk` (build ใหม่ได้เสมอ) |
| คู่มือผู้ใช้ | ✅ | `docs/user-manual.html` (ไทย, มีวิธี config) |
| เครื่องมือ dev | ✅ | `scripts/mic-test.sh` (ทดสอบเสียงพูดจากไมค์ Mac), per-command logging (`make logs`) |
| ทดสอบบน**แท็บเล็ตจริง** | ❌ ยังไม่เคย | **งานแรกของทีมใหม่** |
| Eval corpus + accuracy gate ≥85% | ❌ ยังไม่เริ่ม | Sprint 2 ตามแผนเดิม |

ทุกอย่างอยู่บน `main` ของ `github.com/trindev/Voice-to-Button` (ไม่มี branch ค้าง, working tree สะอาด)

## 2. Onboarding ทีมใหม่ (ครึ่งวันแรก)

```bash
git clone git@github.com:trindev/Voice-to-Button.git && cd Voice-to-Button
# 1) อ่านตามลำดับ: CLAUDE.md → docs/architecture.md → docs/api-contract.md → docs/adr/ → docs/user-manual.html
# 2) รัน backend (ต้องมี Docker/OrbStack):
make up-stub && make smoke     # walking skeleton — ต้องเขียวใน 1 นาที
make test                      # 98 เคสต้องผ่าน
make up                        # โหมด whisper จริง (ครั้งแรกโหลดโมเดล ~460MB รอ warm)
# 3) ทดสอบเสียงพูดจริงจากไมค์เครื่อง (ต้อง brew install sox):
scripts/mic-test.sh            # พูด "วัดความดันผู้ใหญ่" → ต้องได้ intent ถูก
# 4) build แอพ (ต้องมี JDK 17 + Android SDK — ดู §5 เครื่อง dev เดิมติดตั้งไว้แล้ว):
cd android && ./gradlew assembleDebug testDebugUnitTest
```

## 3. แผนงานถัดไป (เรียงตามสัปดาห์ → Demo Day ศุกร์ 14 ส.ค.)

### สัปดาห์ 20–24 ก.ค. — ของจริงเข้าเครื่องจริง (สำคัญสุด)
1. **ติดตั้งบนแท็บเล็ต Android จริงของทีม** (`adb install` + `adb reverse tcp:8000 tcp:8000` — ดูคู่มือ §2.3) ทดสอบพูดจริงทั้ง 9 คำสั่ง — นี่คือ unknown ใหญ่สุดที่เหลืออยู่
2. **อัดเสียงพูดมนุษย์จริง** แทน TTS: golden.wav ใหม่ (fe) + เริ่มเก็บ **eval corpus 50 utterances** (qa/tester — หลายผู้พูด ชาย/หญิง ใกล้/ไกลไมค์ มีเสียงรบกวน)
3. จูนจากข้อมูลจริง: ดู `make logs` ว่า whisper ถอดคำไหนเพี้ยนบ่อย → เพิ่ม synonym ใน `intents.yaml` (ทำตาม skill `add-command` — ระวังกติกา medical ambiguity)

### สัปดาห์ 27–31 ก.ค. — Sprint 2 ตามแผนเดิม (accuracy gate)
4. ทำ `make eval` ให้รันกับ corpus จริง — **gate: intent accuracy ≥85%** ตกเกณฑ์ → ลอง Thonburian fine-tune (`scripts/convert_model.py`) หรือ model `medium` แล้ว `make bench` เทียบ latency
5. **จูน anti-hallucination gate กับเสียงจริง** (`NO_SPEECH_PROB_MAX`/`AVG_LOGPROB_MIN` ใน `whisper_engine.py`) + พิจารณาลดวลีคำสั่งใน `initial_prompt` (ตอนนี้ prompt มีชื่อคำสั่ง → เป็นแหล่ง hallucination — ดู ADR-0002 addendum) — วัดผลด้วย eval ก่อน/หลังทุกครั้ง
6. วัด p50 latency E2E บนแท็บเล็ตจริง — เป้า ≤2.5s

### สัปดาห์ 3–7 ส.ค. — Sprint 3 hardening + demo UX
7. ซ้อม 3 network paths จริง (Wi-Fi / adb reverse / emulator) + อัพเดต IP ใน `network_security_config.xml` ให้ตรงวง demo
8. ซ้อม hot-reload `intents.yaml` บน OrbStack จริง (ระวัง inode gotcha ของ single-file bind-mount กับ editor บางตัว — ทดสอบว่า mtime เปลี่ยนจริง)
9. เก็บ UX: ข้อความ error, ขนาดตัวอักษร overlay ให้อ่านออกจากหลังห้อง, เวลาแสดงผลบนเวที

### สัปดาห์ 10–14 ส.ค. — Sprint 4 freeze + Demo Day
10. Code freeze จันทร์ 10 ส.ค. — หลังจากนั้นแก้เฉพาะ blocker
11. ซ้อมเต็มตาม `docs/demo-script.md` อย่างน้อย 2 รอบ บนเครื่อง demo จริง; pre-pull model ลง volume ก่อนวันจริง (กัน cold download บนเวที); ปุ่ม **Replay** คือแผนสำรองถ้าห้องเสียงดัง
12. ติด tag `v1.0.0-mvp` วัน demo

## 4. Known issues / ความเสี่ยงที่รู้แล้ว (อย่าเสียเวลา debug ซ้ำ)

| เรื่อง | รายละเอียด | ทางแก้ |
|---|---|---|
| ไมค์ emulator บน Mac flaky | บั๊ก qemu `Failed to create voice virtio-snd-mic0` — ช่องเสียงสร้างสำเร็จบ้างไม่บ้างต่อ launch | ต้อง launch ด้วย `-allow-host-audio` + Extended Controls→Microphone เปิด "Enable Host Microphone Access" ปิด "Simulate Insert Headset"; ถ้า transcript ว่างตลอด → ปิด-เปิด emulator ใหม่จนติด; **เครื่องจริงไม่มีปัญหานี้** |
| Whisper hallucinate เป็นคำสั่ง | เสียงขยะ + initial_prompt มีวลีคำสั่ง → เคยหลอนเป็น "ปิดเครื่อง" conf 1.0 | มี gate กรองแล้ว (PR #5) แต่ threshold ยังไม่ tune กับ corpus จริง |
| Emulator + whisper แย่ง CPU เครื่องเดียว | เคยเห็น stt 34s | demo ใช้แท็บเล็ต + Mac รันแค่ backend |
| YAML reserved words | phrase `off`/`on`/`yes`/`no` ใน intents.yaml ต้องใส่ quote ไม่งั้นกลายเป็น boolean | มี comment เตือนในไฟล์แล้ว |
| `adb root` ทำ `adb reverse` หลุด | adbd restart ล้าง forward | ตั้ง `adb reverse` ใหม่หลังใช้ |
| Smoke timeout ตอน model โหลดครั้งแรก | cold download อาจเกิน 180s | pre-pull ก่อน (`make up` ทิ้งไว้จน warm) |

## 5. เครื่องมือบนเครื่อง dev เดิม (Mac เครื่องนี้)

ติดตั้งผ่าน brew แบบ headless แล้ว (ทีมใหม่ใช้เครื่องอื่นต้องลงเอง): OrbStack/Docker, `openjdk@17` (`JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`), `android-commandlinetools` (`sdk.dir=/opt/homebrew/share/android-commandlinetools` ใน `android/local.properties` — ไฟล์นี้ untracked ต้องสร้างเอง), `gradle`, `sox`, adb; AVD `demo-tablet` (pixel_tablet, android-35, arm64) ไว้ทดสอบ

## 6. คำถามจากทีม: "รวมเป็น APK เดียว ยัดโมเดลไว้ในเครื่องเลยได้ไหม?" (คำตอบ tech lead)

**ทำได้ทางเทคนิค แต่อย่าทำก่อน Demo Day** — สรุปเหตุผลและเส้นทาง:

- สิ่งที่ต้อง "ยัด" ไม่ใช่ LLM แต่คือ**โมเดล STT (whisper)** — ส่วน intent matcher เป็น rule-based
  (ตั้งใจเลือกใน ADR-0003 เพื่อความ deterministic) port เป็น Kotlin ได้ง่ายมาก ไม่ต้องใช้ LLM
- ทางเทคนิค: whisper.cpp / sherpa-onnx มี Android bindings; model small quantize (q5) เหลือ ~190MB
  ยัดใน APK sideload ได้ (Play Store ต้องใช้ Play Asset Delivery) — แต่ inference บนแท็บเล็ต CPU
  ช้ากว่า Mac หลายเท่า, กิน RAM ~1GB, ร้อน/กินแบต และ**ความแม่นภาษาไทยบนเครื่องจริงยังไม่เคยวัด**
- เหตุผลที่สถาปัตยกรรมปัจจุบันแยก backend (ADR-0001): สลับ/อัพเกรดโมเดลได้โดยไม่ต้อง build แอพใหม่
  (สำคัญมากตอนจูน accuracy Sprint 2), แก้ชุดคำสั่ง hot-reload ได้กลางเดโม่, และตรงข้อกำหนดเดิมว่ารันบน Docker
- **ข้อดีจริงของ on-device** (privacy/offline ในวอร์ด, ไม่มี network dependency) ทำให้มันเป็น
  **roadmap ที่ถูกต้องหลัง demo** — สอดคล้อง §10 ของ android-app-spec (voice module SDK)
- **เส้นทางที่แนะนำ**: หลัง demo ผ่าน ทำ spike 1 สัปดาห์ — whisper.cpp + small q5 บนแท็บเล็ตจริง
  วัดด้วย **eval corpus ชุดเดียวกับ Sprint 2** (อีกเหตุผลที่ corpus สำคัญ: ใช้ตัดสินใจเรื่องนี้ได้เลย)
  ถ้า accuracy ≥ backend และ latency รับได้ → ค่อยย้าย; โค้ดแอพมี seam รองรับอยู่แล้ว
  (VoiceApi ถูกเรียกที่จุดเดียว สลับเป็น local engine ได้โดย CommandDispatcher/UI ไม่ต้องแก้)
- กติกา scope rule: ถ้าจะทำก่อน demo ต้องระบุว่าแทนงาน MVP ชิ้นไหน — ความเห็น tech lead: **อย่าแลก**

## 7. กติกาที่ห้ามลืม (จาก CLAUDE.md — ฉบับเต็มอ่านที่นั่น)

- **never-guess-press**: ไม่มั่นใจ = UNKNOWN ห้ามเดา; "วัดความดันเด็ก" ต้องเป็น UNKNOWN โดยเจตนา; ปุ่มอันตราย `confirm: true` เสมอ
- **API contract (`docs/api-contract.md`) คือ source of truth** — แก้ contract ก่อนแก้โค้ด และแจ้ง sa
- Git: feature branch → PR → review → **tech lead merge เท่านั้น** (squash); ห้าม push ตรง main
- Scope rule: ฟีเจอร์ใหม่ต้องระบุว่าแทนงาน MVP ชิ้นไหน — ของที่ตัดแล้ว (wake word, streaming, LLM NLU, AccessibilityService) อยู่ roadmap ห้ามหยิบกลับเอง
- แอพนี้เป็น **MVP demo เท่านั้น ห้ามใช้ทางคลินิก** จนกว่าผ่าน safety/regulatory review
