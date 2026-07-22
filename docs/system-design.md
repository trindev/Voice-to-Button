# เอกสารออกแบบระบบ Voice-to-Button — การเชื่อมต่อกับ AI และคู่มือระบบ

> เวอร์ชันซอฟต์แวร์ **v0.5.0** · จัดทำ 2026-07-21 · ปรับปรุง 2026-07-22
> ฉบับ HTML (มีไดอะแกรมสีสไตล์ monitor): [`docs/system-design.html`](system-design.html)

> ⚠️ **คำเตือน:** ระบบนี้เป็น **MVP เพื่อพิสูจน์ความเป็นไปได้เท่านั้น** — แอพเป็น mock UI ไม่ต่อเซ็นเซอร์จริง ค่าทั้งหมดเป็นค่าจำลอง **ห้ามใช้ทางคลินิก**

---

## 1. บทคัดย่อ

- **ปัญหา:** บุคลากรการแพทย์มือไม่ว่าง (ใส่ถุงมือ/ทำหัตถการ) ต้องการสั่งงานเครื่อง Patient Vital Signs Monitor โดยไม่ต้องแตะจอ
- **วิธีการ:** กดปุ่มไมค์แล้วพูดภาษาไทย → AI **ถอดเสียง** (Whisper) → AI **คาดเดาเจตนา** (intent matcher) เทียบกับชุดคำสั่ง → คืน action → แอพกดปุ่มให้เหมือนนิ้วกด
- **ผลลัพธ์:** พิสูจน์ครบวงจร *เสียง → AI → ปุ่มถูกกด* ทั้งโหมด backend (cloud) และ **ออฟไลน์ในเครื่อง (on-device)** ทดสอบบนแท็บเล็ต Android จริง คำสั่งหลักทำงานความมั่นใจ 1.00 ในเวลา ~1–2 วินาที พร้อม **เสียงทวนคำสั่ง** แบบผู้ช่วยเสียง

## 2. ภาพรวมสถาปัตยกรรม

ระบบ 3 ชั้น โดยชั้น AI ย้ายไปอยู่ที่ backend หรือในเครื่องก็ได้ผ่าน interface เดียว (`SttEngine` / `VoiceEngine`)

```mermaid
flowchart LR
    A["📱 แอพ Android<br/>Push-to-talk → WAV 16kHz"] -->|WAV / PCM| B["🧠 AI ชั้น 1<br/>STT (Whisper)"]
    B -->|transcript| C["🧠 AI ชั้น 2<br/>Intent Matcher"]
    C -->|ผล engine| AL["🔁 Custom Alias (v0.5.0)<br/>exact match ทั้งประโยคเท่านั้น"]
    AL -->|"ไม่ตรง (ผ่านตามเดิม) หรือ button binding"| D["👆 CommandDispatcher<br/>กดปุ่มบนจอ mock"]
    AL -->|region binding| G["🖐️ Gesture Injection<br/>ฉีด MotionEvent จริง (ผ่าน InjectionGuard)"]
    AL -.->|เสียงทวน| A
```

## 3. การเชื่อมต่อกับ AI — หัวใจของระบบ

AI ทำงาน 2 ขั้น: **ถอดเสียง** แล้ว **คาดเดาเจตนา** โดยมีด่านความปลอดภัยคั่นก่อนสั่งกดปุ่ม

### 3.1 ขั้นที่ 1 — Speech-to-Text (Whisper)

เสียง (WAV 16kHz mono PCM16 ≤10s) → Whisper ตั้งค่าเจาะจงไทย (`language="th"`, `beam_size=1`, `vad_filter`, `initial_prompt` ใส่คำสั่งช่วยเอนเอียง) → *transcript*

**ด่านกัน AI หลอน (ADR-0002):** เสียงเงียบ/รบกวนทำให้ Whisper หลอนเป็นข้อความมั่ว (และเพราะ initial_prompt มีคำสั่ง จึงอาจหลอนเป็น "คำสั่งจริง") — ระบบทิ้ง segment ที่โมเดลเองบอกว่าไม่น่าเชื่อถือ (`no_speech_prob>0.6` และ `avg_logprob<-1.0`) และยุบ segment ซ้ำ ก่อนส่งต่อ

### 3.2 ขั้นที่ 2 — Intent Matcher

matcher แบบ rule-based ที่ deterministic (อธิบายได้ ทดสอบเป็นตารางได้ ไม่ใช่ LLM) เทียบกับ registry `backend/intents.yaml`

```mermaid
flowchart LR
    T[transcript] --> N[1 Normalize<br/>ตัดคำสุภาพ/ช่องว่าง]
    N --> E[2 Exact<br/>longest-match-wins]
    E --> G{3 Guard<br/>กำกวม?}
    G -->|ใช่| U[UNKNOWN]
    G -->|ไม่| F[4 Fuzzy<br/>RapidFuzz ≥82]
    F -->|ผ่าน| ACT[5 action + confidence]
    F -->|ไม่ผ่าน| U
    U --> X["action = NONE<br/>แอพแจ้ง ไม่เข้าใจ · ไม่กดปุ่ม"]
```

### 3.3 หลักการ never-guess-press

**กดผิดแย่กว่าไม่กด** — ทุกความไม่แน่นอนจบที่ UNKNOWN:

- **Single-token gating** — คำโดด/คำกว้างห้ามจับตรงตัว ต้องผ่าน threshold สูงกว่า (+10)
- **Extendable-stem guard (ADR-0003)** — "วัดความดัน" เป็นต้นคำของหลายปุ่ม ถ้ามีคำต่อท้ายที่ไม่รู้จัก (เช่น STT ถอด "เด็ก"→"ดิก") → UNKNOWN
- **Medical ambiguity (ADR-0004)** — "วัดความดันเด็ก" กำกวม Teen/Infant (แรงบีบ cuff ต่างกัน) → UNKNOWN โดยเจตนา
- **STT hallucination gate (ADR-0002)** — ทิ้ง segment ไม่น่าเชื่อถือก่อนถึง matcher
- **Confirmation** — คำสั่งอันตราย (`POWER_OFF`, `confirm=true`) ต้องมี dialog ยืนยันก่อนเสมอ

### 3.4 สัญญาผลลัพธ์ (action contract)

```json
{
  "transcript": "วัดความดันผู้ใหญ่",
  "intent": "START_BP_ADULT",
  "action": { "type": "PRESS", "target": "start_bp_adult", "confirm": false },
  "confidence": 1.00,
  "timings_ms": { "stt": 1200, "intent": 4, "total": 1250 }
}
```

`type` ∈ `PRESS · TOGGLE · NONE` · `intent=UNKNOWN` ↔ `action={NONE,null}` เสมอ

### 3.5 เสียงทวนคำสั่ง (read-back)

หลังเข้าใจคำสั่ง ระบบพูดทวนกลับด้วย **เสียงไทยในเครื่อง** (Android TextToSpeech, ออฟไลน์) แบบผู้ช่วยเสียง Siri/Google เช่นพูด "วัดความดันผู้ใหญ่" หรือถ้าไม่เข้าใจพูด "ไม่เข้าใจคำสั่ง กรุณาพูดอีกครั้ง"

## 4. สองโหมดของชั้น AI

โค้ดแอพชุดเดียว UI/ตัวกดปุ่มเดียวกัน ต่างกันแค่ "ชั้น AI อยู่ที่ไหน" ผ่าน seam `VoiceEngine`

| | **Cloud** (flavor: cloud) | **On-device** (flavor: onDevice) |
|---|---|---|
| ชั้น AI | backend `voice-api` (Docker) | ในเครื่องล้วน (sherpa-onnx + Kotlin matcher) |
| ขนาด APK | ~9 MB | ~476 MB (ฝังโมเดล) |
| เครือข่าย | ต้องมี | **ออฟไลน์ 100%** (ลบสิทธิ์ INTERNET) |
| ความแม่นไทย | แม่นสุด | น้อยกว่า (โมเดลฟรี multilingual) |
| เหมาะกับ | demo ที่ต้องแม่นทุกคำสั่ง | ไม่มีเครือข่าย / privacy |

**ทั้งสองเข้าใจทุก phrase เท่ากัน** — matcher on-device คอมไพล์จาก `intents.yaml` ตัวเดียวกับ backend (`compile_intents.py`) จึงมีชุดคำสั่งและกฎความปลอดภัยครบเหมือนกัน ต่างเพียงคุณภาพการถอดเสียง

## 5. ลำดับการทำงาน end-to-end (โหมด on-device, ไม่มีเครือข่าย)

```mermaid
sequenceDiagram
    participant U as ผู้ใช้
    participant App as แอพ
    participant STT as Whisper (ในเครื่อง)
    participant M as Matcher
    participant UI as จอ mock
    U->>App: กดปุ่ม Voice ค้าง + พูด + ปล่อย
    App->>App: อัด PCM 16kHz → WAV (สั้น <0.3s ทิ้ง)
    App->>STT: samples
    STT-->>App: transcript (ผ่านด่านกัน hallucination)
    App->>M: transcript
    M-->>App: action + confidence
    App->>UI: กดปุ่มเป้าหมาย (ผ่าน confirm ถ้ามี)
    App-->>U: overlay + เสียงทวนคำสั่ง
    UI-->>U: ความดันวิ่ง + กราฟ vital (ค่าจำลอง)
```

## 6. ชุดคำสั่งเสียง (9 intents)

| พูดว่า (ตัวอย่าง) | Intent | Action |
|---|---|---|
| "วัดความดันผู้ใหญ่" / "วัดความดัน" | `START_BP_ADULT` | PRESS start_bp_adult |
| "วัดความดันผู้ใหญ่ตัวใหญ่" / "คนอ้วน" | `START_BP_ADULT_FAT` | PRESS start_bp_adult_fat |
| "วัดความดันวัยรุ่น" / "เด็กโต" | `START_BP_TEEN` | PRESS start_bp_teen |
| "วัดความดันทารก" / "เด็กเล็ก" | `START_BP_INFANT` | PRESS start_bp_infant |
| "ขนาดคัฟ" / "เปลี่ยนขนาดผ้าพันแขน" | `PRESS_CUFF_SIZE` | PRESS cuff_size |
| "เปิด/ปิดอาร์อาร์" / "วัดการหายใจ" | `TOGGLE_RR` | TOGGLE rr |
| "เปิด/ปิดอีเคจี" / "คลื่นไฟฟ้าหัวใจ" | `TOGGLE_EKG` | TOGGLE ekg |
| "เปิด/ปิดโอทูเอส" / "ออกซิเจน" | `TOGGLE_O2S` | TOGGLE o2s |
| "ปิดเครื่อง" / "ออฟ" / "off" | `POWER_OFF` | PRESS power_off · **confirm** |
| "วัดความดันเด็ก" (กำกวม) | `UNKNOWN` | NONE — ถามผู้ใช้ให้ระบุ |

นอกจากชุดมาตรฐานนี้ ผู้ใช้เพิ่มวลีของตัวเองต่อเครื่องได้จากหน้าแอพ — ดูข้อ 7

## 7. ชั้นคำสั่งที่ผู้ใช้ตั้งเอง (custom command mapping — ใหม่ใน v0.5.0)

ผู้ใช้ผูก "คำพูดของตัวเอง" ได้จากหน้าแอพ (⚙ → **ตั้งค่าคำสั่งเสียง**) โดยไม่ต้องแก้ `intents.yaml` / build ใหม่ ทำงานเหมือนกันทั้ง flavor cloud และ onDevice เก็บ per-device ใน SharedPreferences และ**ไม่แตะ backend / API contract แม้แต่บรรทัดเดียว** (ADR-0006; วิธีใช้ทีละขั้นดู [`docs/command-config.md`](command-config.md))

### 7.1 binding มี 2 แบบ

| | ผูกกับปุ่ม (button binding) | วาดพื้นที่เอง (region binding) |
|---|---|---|
| ผลเมื่อวลีติด | dispatch action จาก `IntentCatalog` (mirror ของ contract ทั้ง 9 intents) ผ่าน CommandDispatcher เดิม | ฉีด `MotionEvent` จริงตรงกลางพื้นที่ที่วาด — "จิ้มจอแทนนิ้ว" |
| ท่าทาง | กดปุ่มเป้าหมาย (เส้นทางปกติ) | แตะ (tap) / แตะสองครั้ง (double tap) / กดค้าง (long press) |
| confirm gate | คงเดิมผ่าน catalog — `POWER_OFF` ยัง confirm=true | ผ่าน UI จริงใต้จุดฉีด — จิ้มโดนปุ่ม OFF ก็ยังขึ้น dialog ยืนยัน |

### 7.2 alias pass แบบ exact match — never-guess-press คงเดิม

```mermaid
flowchart LR
    E["ผล engine<br/>transcript + intent"] --> N["normalize<br/>pipeline เดียวกับ matcher"]
    N --> Q{"เท่ากับวลี custom<br/>ทั้งประโยคเป๊ะ?"}
    Q -->|ไม่ตรง| P["ผล engine ผ่านต่อตามเดิม<br/>(UNKNOWN ยังเป็น UNKNOWN)"]
    Q -->|button| D["CommandDispatcher<br/>conf 1.0 · confirm gate คงเดิม"]
    Q -->|region| G["Gesture Injection<br/>conf 1.0 · ผ่าน InjectionGuard"]
```

- ทำงาน**หลัง** `engine.recognize()` คืนผล (`MonitorViewModel.handleOutcome` → `findAlias`) — matcher ทั้ง backend และ `OnDeviceMatcher` **ไม่ถูกแก้เลย** กติกา never-guess-press เดิมครบทุกข้อ
- เทียบแบบ **whole-string equality เท่านั้น** (ไม่ fuzzy ไม่ substring): "ปิดจอมอนิเตอร์" ไม่ trigger วลีที่ตั้งไว้ว่า "ปิดจอ"
- ตรง → binding ทำงานด้วย confidence 1.0 — วลีที่ผู้ใช้ตั้งเองชนะผล engine (เจตนา explicit ของผู้ใช้ชัดกว่าการคาดเดาของระบบ)

### 7.3 validation ตอน save (pure logic, unit-tested)

ปฏิเสธ: วลีสั้นเกิน (<2 ตัวอักษรหลัง normalize) · วลีกำกวมทางการแพทย์ · วลีชน builtin ของปุ่มอื่น · วลีซ้ำ builtin ของปุ่มเดียวกัน · วลีซ้ำ custom เดิม — สำหรับ region binding วลีชน builtin ใดๆ ถูกปฏิเสธทั้งหมด

กติกากำกวมทางการแพทย์เป็น **class rule** (`CustomCommands.isAmbiguousPediatricBp`) ไม่ใช่แค่ blocklist ตายตัว: วลีที่ normalize แล้วมีคำกลุ่มความดัน (ความดัน/บีพี/bp) ร่วมกับ "เด็ก" โดย**ไม่มี**ตัวขยายชี้ชัด (เด็กโต/เด็กเล็ก/ทารก/วัยรุ่น) → ปฏิเสธทั้งหมด (จับ variant เช่น "บีพีของเด็ก" ที่รายการตายตัวจับไม่ได้ — ADR-0004)

### 7.4 injection guard 2 ชั้น (region binding)

- กติกาเป็น pure function เดียว (`InjectionGuard`): **ห้ามฉีด**ขณะมี dialog ใดๆ ค้าง (confirm / cuff size / settings) / จอกำลังดับ (power-off blackout) / อยู่ใน mapping mode — แจ้ง "ปิดกล่องโต้ตอบก่อน แล้วลองใหม่" แทน โดยไม่อัพเดต overlay/ไม่พูดทวน (ห้ามแสดงเหมือนคำสั่งทำงานแล้ว)
- เช็ค **2 ชั้น**: ตอน ViewModel ปล่อย gesture event และ**ก่อน dispatch MotionEvent ทุกตัว**ใน Activity — gesture หนึ่งกินเวลาได้ถึง ~800ms (long press) ระหว่างนั้น dialog อาจเด้งขึ้น: กดที่ค้างอยู่จะถูกจบด้วย `ACTION_CANCEL` แทน UP

### 7.5 ฐานพิกัดเดียวทั้งวาดและฉีด

พื้นที่เก็บเป็นสัดส่วน (%) ของ **Compose root** และตอนฉีดแปลงเป็นพิกัด window ผ่าน `LayoutCoordinates.localToWindow` ใน Compose เอง — ไม่คำนวณจากขนาด decorView (บน Android 8–14 ที่มี navigation bar decor ใหญ่กว่า content จุดฉีดจะคลาดจนเสี่ยงกดผิดปุ่ม)

## 8. คู่มือระบบ

### 8.1 ติดตั้งและรัน

**Cloud** (ต้องมี Docker/OrbStack):
```sh
make up            # backend (whisper) — รอ warm=true
make smoke         # go/no-go end-to-end
cd android && ./gradlew installCloudDebug   # + adb reverse tcp:8000 tcp:8000
```

**On-device** (ออฟไลน์):
```sh
scripts/fetch-ondevice-assets.sh            # ดึงโมเดล + native lib (ครั้งเดียว, ไม่ commit)
cd android && ./gradlew assembleOnDeviceDebug
adb install -r app/build/outputs/apk/onDevice/debug/app-onDevice-debug.apk
```

### 8.2 การใช้งาน

- รอ health chip มุมขวาบนเป็น **สีเขียว** (เช่น `on-device/whisper-small`)
- **กดปุ่ม Voice ค้าง → พูด → ปล่อย** ระบบถอดเสียง กดปุ่มให้ และ **พูดทวนคำสั่ง**
- ไอคอน **⚙ → "ตั้งค่าคำสั่งเสียง"** — ผูกวลีของตัวเองกับปุ่มหรือพื้นที่ที่วาดเอง (ดูข้อ 7)
- ปุ่ม **Reset** เคลียร์ค่าที่วัด/กราฟกลับสถานะว่าง
- "ปิดเครื่อง" → dialog ยืนยัน → กด **ยืนยัน** เพื่อปิดแอพจริง

### 8.3 ปรับแต่งชุดคำสั่ง (hot-reload)

แก้ `backend/intents.yaml` เซฟแล้วมีผลทันที กติกา: อย่าใส่คำโดด/กว้างเป็น phrase, ห้ามใส่วลีกำกวมทางการแพทย์, ปุ่มอันตรายตั้ง `confirm: true`, คำสงวน YAML (`off`) ต้อง quote; on-device คอมไพล์ registry ใหม่ด้วย `compile_intents.py` แล้ว build ใหม่

### 8.4 แก้ปัญหา

| อาการ | สาเหตุ | วิธีแก้ |
|---|---|---|
| chip แดง | (cloud) backend ไม่ถึง | `make up` + `adb reverse tcp:8000 tcp:8000` |
| chip เหลืองค้าง | โมเดลกำลังโหลด | รอจนเขียว |
| "ไม่เข้าใจคำสั่ง" บ่อย | เสียงถูกถอดเพี้ยน | ดู transcript ใน overlay → พูดชัด หรือเพิ่ม synonym |
| ติดตั้ง APK ไม่ได้ (Xiaomi) | USER_RESTRICTED | เปิด "Install via USB" ใน Developer options |

## 9. ระเบียบวิธีพัฒนาด้วยทีม AI Agent

โครงการพัฒนาโดย AI agent (Claude) เป็น tech lead ประสานทีม sub-agent เฉพาะทาง (pm/sa/be/fe/qa/tester/doc-writer) แบบขนาน ทุกฟีเจอร์ผ่าน PR + review + Definition of Done (build/test/ตรง contract/เอกสาร) แล้ว tech lead squash-merge เข้า main การตัดสินใจเชิงสถาปัตยกรรมบันทึกเป็น **ADR-0001…0006**

```mermaid
flowchart LR
    L["Tech Lead (Claude)<br/>วางแผน · review · merge"] -->|มอบงาน| S["sub-agents<br/>pm sa be fe qa tester doc"]
    S -->|PR| G["Gate: review + DoD"]
    G -->|squash| M["main (tech lead merge)"]
```

## 10. ข้อจำกัดและแผนถัดไป

- **ความแม่น STT on-device** — Whisper multilingual ฟรีถอดไทยแม่นน้อยกว่า backend; คำสั่งหลักใช้ได้ คำอื่นบางส่วนตกเป็น UNKNOWN แบบปลอดภัย
- **ทางแก้** — whisper.cpp (รองรับ initial_prompt, decoder ไม่ตัดสั้น) หรือ Thonburian Thai fine-tune → ONNX/ggml; วัดผลด้วย eval corpus เดียวกับ Sprint 2
- **Accuracy gate** — เป้า intent accuracy ≥85% บน corpus ไทยจริง (ยังไม่วัด)
- **ขอบเขต MVP** — mock UI; การเชื่อมเข้าแอพ monitor จริงเป็น roadmap (voice module SDK / AccessibilityService) หลังผ่าน safety/regulatory

## 11. อ้างอิงในคลังโค้ด

| หัวข้อ | ไฟล์ |
|---|---|
| สถาปัตยกรรม · seams | `docs/architecture.md` |
| API contract | `docs/api-contract.md` · `docs/api/openapi.yaml` |
| ADR 0001–0006 | `docs/adr/` |
| คู่มือผู้ใช้ (screenshot) | `docs/user-manual.html` |
| ตั้งค่าคำสั่งเสียงในแอพ (วิธีใช้) | `docs/command-config.md` |
| ชั้น alias · validation · guard (client) | `android/.../commands/` (`IntentCatalog` `CustomCommands` `InjectionGuard`) |
| แอพออฟไลน์ | `docs/android-ondevice.md` |
| ชุดคำสั่ง | `backend/intents.yaml` |
| matcher (backend) | `backend/app/intent/matcher.py` |
| matcher (on-device Kotlin) | `android/.../ondevice/OnDeviceMatcher.kt` |
| คลังโค้ด | github.com/trindev/Voice-to-Button |
