# Architecture — Voice-to-Button MVP

> จัดทำโดย: solution architect (sa) — อิง DECISION RECORD ของ tech lead (2026-07-17)
> เอกสารคู่กัน: ADR ใน `docs/adr/`, workflow ใน `docs/git-workflow.md`

---

## 1. บริบทและเป้าหมาย

**Mission:** พิสูจน์ end-to-end ว่า ผู้ใช้พูดคำสั่งภาษาไทย → AI ถอดเสียง (STT) → คาดเดาเจตนา (intent inference) เทียบกับ command registry → แอพ Android กดปุ่มตามคำสั่งจริง

**Target app: Patient Vital Signs Monitor** — แอพเป้าหมายคือแอพ monitor สัญญาณชีพบนแท็บเล็ต Android (ผลิตภัณฑ์จริงของทีม — ภาพอ้างอิง `docs/android-ui-ref/S__35872773.jpg`) use case คือบุคลากรการแพทย์มือไม่ว่าง (ใส่ถุงมือ/ทำหัตถการ) สั่งเครื่องด้วยเสียงภาษาไทย MVP นี้ทำ **mock UI เลียนแบบหน้าจอ monitor** (waveform placeholder, ค่า vital ว่าง) แล้วให้เสียงกดปุ่มคอลัมน์ขวา (Start BP 4 โหมด, Cuff Size, RR/EKG/O2S, OFF); post-MVP ค่อย integrate เข้าแอพจริงเป็น voice module/SDK — รายละเอียด ชุดคำสั่ง 9 intents, default Adult, กติกากำกวม และ disclaimer (ยังไม่ใช่ clinical use) อยู่ใน [ADR-0004](adr/0004-target-app-patient-monitor.md)

เงื่อนไขสำคัญ:

- Backend ทั้งหมดรันใน **Docker บน OrbStack (Apple Silicon, CPU-only)** — ตัว Docker backend เป็นส่วนหนึ่งของสิ่งที่ demo ให้ stakeholder ดู ไม่ใช่แค่เบื้องหลัง
- **Core principle: "never guess-press"** — ถ้า confidence ต่ำกว่า threshold ต้องตอบ `UNKNOWN` และแอพแจ้ง "ไม่เข้าใจคำสั่ง" ห้ามเดามั่วแล้วกดผิดปุ่ม (กดผิดปุ่มแย่กว่าไม่กดเสมอ)
- Timeline 4 สัปดาห์ Demo Day ศุกร์ 2026-08-14 — ทุก decision เอียงไปทาง "เดโม่สำเร็จแน่นอน" มากกว่า "สถาปัตยกรรมสวยงาม"
- Target latency E2E: **p50 ≤ 2.5s** (พูดจบ → ปุ่มถูกกด)

---

## 2. Component diagram

```mermaid
flowchart LR
    subgraph phone["Android Phone"]
        UI["Monitor Mock Screen<br/>(Compose: Start BP x4, Cuff Size,<br/>RR/EKG/O2S, OFF + confirm dialog)"]
        PTT["Push-to-Talk<br/>AudioRecord 16kHz mono PCM16<br/>+ WAV wrapper"]
        DISP["CommandDispatcher<br/>action → onClick + animation"]
        HC["Health Chip<br/>poll /v1/healthz ทุก 10s"]
        HTTP["OkHttp client<br/>(timeout 15s, base URL ตั้งได้)"]
        PTT --> HTTP
        HTTP --> DISP
        DISP --> UI
        HC --> HTTP
    end

    subgraph mac["Mac (Apple Silicon) — OrbStack"]
        subgraph docker["Docker: voice-api (port 8000)"]
            API["FastAPI + Uvicorn<br/>/v1/healthz · /v1/command · /v1/command/text"]
            STT["app/stt/<br/>SttEngine: WhisperEngine | StubEngine"]
            INT["app/intent/<br/>IntentMatcher: rule-based + fuzzy"]
            API --> STT
            API --> INT
        end
        YAML[("intents.yaml<br/>bind-mount :ro<br/>hot-reload (mtime)")]
        VOL[("named volume models<br/>/models, HF_HOME=/models")]
        INT -.-> YAML
        STT -.-> VOL
    end

    HTTP -- "HTTP (LAN / adb reverse / 10.0.2.2)" --> API
```

---

## 3. Sequence diagram — 1 คำสั่งเสียง end-to-end (พร้อม latency budget)

Budget รวม p50 ≤ **2.5s** จากปล่อยนิ้ว → ปุ่มถูกกด (ตัวเลขคือ budget ต่อขั้น จะยืนยันจริงด้วย `make bench` ใน Sprint 2)

```mermaid
sequenceDiagram
    autonumber
    actor U as ผู้ใช้
    participant A as Android App
    participant F as FastAPI (voice-api)
    participant S as SttEngine (WhisperEngine)
    participant I as IntentMatcher

    U->>A: กดค้าง + พูด "วัดความดันผู้ใหญ่" + ปล่อย
    Note over A: ห่อ PCM → WAV client-side<br/>budget ~20ms
    A->>F: POST /v1/command (multipart, field "audio")
    Note over A,F: network LAN / adb reverse<br/>budget ~50-150ms (payload ~2-4s เสียง)
    F->>F: validate WAV 16kHz mono PCM16 (ไม่ผ่าน → 400)
    F->>S: transcribe(wav_bytes)
    Note over S: faster-whisper CT2 int8 CPU<br/>beam_size=1, vad_filter, initial_prompt<br/>budget ~1000-1500ms (ตัวหนักสุด)
    S-->>F: TranscriptResult "วัดความดันผู้ใหญ่"
    F->>I: match(text)
    Note over I: normalize → strip particles → newmm<br/>→ exact longest-match-wins → fuzzy hybrid ≥82<br/>budget ~5ms (+ mtime check hot-reload)
    I-->>F: MatchResult START_BP_ADULT, conf 1.0
    F-->>A: 200 {transcript, intent, action, confidence, timings_ms}
    Note over F,A: network กลับ budget ~20ms
    A->>A: CommandDispatcher → onClick(start_bp_adult)
    Note over A: pressed animation 400ms + แสดง<br/>transcript/intent/confidence/latency
    Note over U,I: รวม p50 target ≤ 2500ms<br/>(STT กิน ~60% — ที่เหลือคือ headroom)

    alt confidence < threshold / ambiguous (เช่น "วัดความดันเด็ก")
        I-->>F: UNKNOWN (confidence = best score ที่ไม่ผ่านเกณฑ์ของ phrase นั้นๆ)
        F-->>A: 200 intent=UNKNOWN, action={type:NONE, target:null}
        A->>U: แสดง "ไม่เข้าใจคำสั่ง" / ถามให้ระบุ — never guess-press
    end
```

---

## 4. Components + tech choices + เหตุผล

### 4.1 voice-api (Docker service เดียว)

| ส่วน | Tech | เหตุผล |
|---|---|---|
| Web framework | **Python 3.11 + FastAPI + Uvicorn** (port 8000) | ecosystem ML เป็น Python อยู่แล้ว (faster-whisper, PyThaiNLP) — ภาษาเดียวจบ; FastAPI ให้ multipart, validation, JSON response ครบโดยเขียนน้อย; async ไม่จำเป็นแต่ไม่ขวาง |
| STT | **faster-whisper (CTranslate2, int8) บน CPU** — default `small`, ทางเลือก Thonburian Thai fine-tune (`/models/thonburian-small-ct2`), `medium` = accuracy mode (RAM ~6GB) | CT2 int8 เร็วสุดบน CPU-only container; whisper.cpp เสีย Metal ใน container จึงไม่มีแต้มต่อ; Vosk ไม่มี model ไทย; cloud STT ขัด constraint → รายละเอียดใน [ADR-0002](adr/0002-stt-engine-and-model.md) |
| StubEngine | ตอบ transcript คงที่ "วัดความดันผู้ใหญ่" | walking skeleton Sprint 1 + CI เร็วโดยไม่ต้องโหลด model; smoke test deterministic (คาด `START_BP_ADULT`) |
| Intent | **rule-based: PyThaiNLP (normalize, newmm) + RapidFuzz hybrid** (`partial_ratio` เมื่อ input ยาวกว่า phrase, `ratio` เมื่อสั้นกว่า/เท่ากับ; ≥ 82, gated +10) + exact longest-match-wins + extendable-stem guard (phrase ที่เป็น prefix ของ phrase ยาวกว่าใน intent อื่น ถ้ามี residue ไม่รู้จักต่อท้าย → UNKNOWN) | deterministic, debug ได้, latency ~ms, ตอบโจทย์ 9 intents; upgrade path ชัด → [ADR-0003](adr/0003-intent-matching.md) |
| Registry | **intents.yaml** bind-mount `:ro`, hot-reload ด้วย mtime check ต่อ request | ราคาถูกกว่า watchdog มาก; เป็นจุดขายในเดโม่ (เพิ่ม synonym สดๆ ใช้ได้ทันที) |
| Model weights | named volume `models` → `/models`, `HF_HOME=/models` | โหลดครั้งเดียว survive `compose down`; ห้าม commit weights ลง git |

Decode params (ค่าคงที่ในโค้ด): `language="th"`, `beam_size=1`, `vad_filter=True`, `condition_on_previous_text=False`, `initial_prompt="วัดความดันผู้ใหญ่ ผู้ใหญ่ตัวใหญ่ วัยรุ่น ทารก ขนาดคัฟ เปิดอีเคจี ปิดอีเคจี อาร์อาร์ โอทูเอส ปิดเครื่อง"` — beam_size=1 เอา latency, initial_prompt bias vocabulary เข้าหา domain การแพทย์

หลัง decode มี **anti-hallucination segment gate** (`whisper_engine.filter_segments`): ทิ้ง segment ที่ `no_speech_prob > 0.6` และ `avg_logprob < -1.0` และยุบ segment ที่ซ้ำติดกัน ก่อนส่ง transcript เข้า matcher — กันเสียงเงียบ/noise กลายเป็นข้อความหลอนแล้วไปกดปุ่มผิด (ADR-0002 addendum)

Env vars: `STT_ENGINE=whisper|stub`, `WHISPER_MODEL=small|<path>|medium`

### 4.2 API contract (v1)

- `GET /v1/healthz` → 200 `{"status":"ok","engine":"whisper","model":"small","warm":true}` — `warm=false` + HTTP 200 ระหว่างโหลด model; compose healthcheck ถือว่า healthy เมื่อ `warm==true`
- `POST /v1/command` — multipart/form-data field `audio` = WAV 16kHz mono PCM16 ยาว ≤10s → 200 `{request_id, transcript, intent, action:{type,target}, confidence, timings_ms:{stt,intent,total}}`; 400 ถ้า WAV ไม่ผ่าน validation/ไม่มี field; 503 ถ้ายังไม่ warm
- `POST /v1/command/text` — JSON `{"text":"..."}` → เหมือนข้างบนแต่ `transcript=input`, `timings_ms.stt=0` — เอาไว้จูน intent โดยไม่ต้องมีเสียง (QA ใช้ตัวนี้); text ว่าง/whitespace ล้วน → 400
- `action.type` ∈ `PRESS | TOGGLE | NONE`; `action.confirm` (optional bool, default false) — true = แอพต้องแสดง confirmation dialog ก่อนกดจริง (ใช้กับ `POWER_OFF`) — additive field ไม่ breaking
- `intent=UNKNOWN` → `action={"type":"NONE","target":null}`, confidence = best score ที่ไม่ผ่านเกณฑ์ของ phrase นั้นๆ (กรณี gated phrase อาจเกิน base threshold ได้)

เหตุผลออกแบบ: `timings_ms` แยก stt/intent/total ทำให้ latency overlay บนแอพและ `make bench` ใช้ข้อมูลเดียวกัน; `/v1/command/text` แยก STT ออกจาก intent ทำให้จูน/regression intent ได้อิสระ

### 4.3 Android app (นอก Docker)

| ส่วน | Tech | เหตุผล |
|---|---|---|
| App | **Kotlin 2.x + Jetpack Compose**, single activity, minSdk 26 / targetSdk 35 | stack มาตรฐานปัจจุบัน; single activity พอสำหรับ 1 หน้า demo + settings |
| อัดเสียง | **Push-to-talk** — AudioRecord 16kHz mono PCM16, ห่อ WAV client-side | ไม่มี VAD/wake word → ตัด failure mode ทั้งชุด; format ตรง Whisper พอดี ไม่ต้อง resample ฝั่ง server |
| Network | OkHttp, timeout 15s, base URL แก้ได้ใน Settings, cleartext HTTP เฉพาะ LAN ผ่าน networkSecurityConfig | เขียน client มือ (ตัด OpenAPI codegen); base URL ตั้งได้ = สลับ 3 network path หน้างานได้ |
| Dispatcher | CommandDispatcher รับ `{type,target,confirm}` → ยิง onClick เดียวกับนิ้วกด + pressed animation 400ms; `confirm=true` (POWER_OFF) ต้องผ่าน confirmation dialog ก่อน ห้าม execute ตรง | พิสูจน์ว่า "กดจริง" ไม่ใช่แค่เปลี่ยนสี; แถบ transcript/intent/confidence/latency = ความโปร่งใสตอนเดโม่; dialog = safety สำหรับปุ่มอันตราย |
| Health chip | poll `GET /v1/healthz` ทุก 10s | รู้ก่อนพูดว่า backend ตาย — กัน dead air บนเวที |
| Replay | ส่ง golden WAV (bundled assets) ผ่าน backend จริง | ประกันสำเร็จอย่างน้อย 1 ครั้งในห้องเสียงดัง — backup ladder ขั้นแรก |

### 4.4 Infra

`docker-compose.yml` (root): service `voice-api`, build `./backend`, port `8000:8000`, volume `models:/models` + bind-mount `./backend/intents.yaml:/app/intents.yaml:ro`, `mem_limit 4g`, healthcheck = python urllib GET `/v1/healthz` เช็ค `warm==true` (interval 10s, start_period 120s รองรับโหลด model ครั้งแรก) — `docker compose ps` โชว์ healthy บนเวทีได้เลย

Makefile: `up`, `up-stub`, `down`, `logs`, `build`, `test`, `smoke`, `bench`, `eval`, `demo` (go/no-go 10 นาทีก่อนขึ้นเวที)

---

## 5. โครงสร้าง module ภายใน voice-api + seam สำหรับโตเป็น multi-service

```
backend/
├── app/
│   ├── main.py            # FastAPI app, routes /v1/*, wiring
│   ├── stt/               # ── seam #1 ──
│   │   ├── base.py        # SttEngine.transcribe(wav_bytes) -> TranscriptResult
│   │   ├── whisper_engine.py   # faster-whisper CT2 int8
│   │   └── stub_engine.py      # canned transcript (CI / walking skeleton)
│   └── intent/            # ── seam #2 ──
│       └── matcher.py     # IntentMatcher.match(text) -> MatchResult
│                          #   (รวม intents.yaml loader + mtime hot-reload)
├── intents.yaml
└── tests/                 # matcher table tests + API TestClient (stub mode)
scripts/                   # (root) convert_model.py, make_fixture.py, smoke.sh,
                           # mic-test.sh, fixtures/, corpus/ (Sprint 2)
```

**Seam design:** สอง interface — `SttEngine.transcribe(wav_bytes) -> TranscriptResult` และ `IntentMatcher.match(text) -> MatchResult` — คือเส้นแบ่ง service ในอนาคต ทุกอย่างที่ route รู้จักคือ 2 method นี้เท่านั้น:

- **แตกเป็น multi-service:** แทน in-process implementation ด้วย HTTP/gRPC client ที่มี signature เดียวกัน (`RemoteSttEngine`, `RemoteIntentMatcher`) — route layer และ API contract ไม่ต้อง rewrite เพราะ contract ภายใน (bytes-in/dataclass-out, text-in/dataclass-out) ไม่ผูก transport
- interface รับ **wav_bytes / text ล้วน** โดยเจตนา — ไม่รับ request object ของ FastAPI, ไม่แชร์ state — จึง serialize ข้าม network ได้ทันที
- `StubEngine` พิสูจน์ seam นี้ตั้งแต่ Sprint 1: ถ้าสลับ stub↔whisper ได้ด้วย env var เดียว การสลับเป็น remote ก็เป็นแค่ implementation ที่สาม
- ที่ยังไม่แตกวันนี้: judge panel ให้ single-container ชนะที่ feasibility/risk → [ADR-0001](adr/0001-single-container-backend.md)

---

## 6. Network topology — มือถือ ↔ OrbStack (3 path, ซ้อมทุกทาง)

```mermaid
flowchart TB
    subgraph p1["Path 1 — Wi-Fi / hotspot (primary)"]
        A1["มือถือจริง<br/>base URL = http://&lt;Mac-IP&gt;:8000"]
        W(("Wi-Fi / hotspot<br/>วงเดียวกัน"))
        M1["Mac: OrbStack publish 8000 บน host"]
        A1 --> W --> M1
    end
    subgraph p2["Path 2 — USB + adb reverse (first-class backup)"]
        A2["มือถือจริง<br/>base URL = http://127.0.0.1:8000"]
        U["สาย USB<br/>adb reverse tcp:8000 tcp:8000"]
        M2["Mac: localhost:8000 → voice-api"]
        A2 --> U --> M2
    end
    subgraph p3["Path 3 — Emulator (dev)"]
        A3["Android emulator<br/>base URL = http://10.0.2.2:8000"]
        M3["Mac host loopback → voice-api"]
        A3 --> M3
    end
```

| Path | ใช้เมื่อ | จุดแข็ง | จุดเสี่ยง |
|---|---|---|---|
| 1. Wi-Fi/hotspot → Mac IP | เดโม่หลัก | ไร้สาย ดูเป็นธรรมชาติ | Wi-Fi งานอีเวนต์เชื่อไม่ได้, client isolation, IP เปลี่ยน |
| 2. USB + `adb reverse` | Wi-Fi ล่ม | ไม่พึ่ง network ใดๆ — deterministic ที่สุด | ต้องมีสาย + adb; ซ้อมล่วงหน้าใน Sprint 3 |
| 3. Emulator `10.0.2.2` | dev รายวัน | ไม่ต้องมีอุปกรณ์ | ไม่ใช่ mic จริง ไม่ใช้เดโม่ |

Backup ladder วันเดโม่: replay button → adb reverse → วิดีโอที่อัดไว้

---

## 7. Upgrade path ของ intent matching

MVP ตั้งใจเริ่มที่ขั้น 1 และวาง seam ให้ขั้น 2–3 เป็น drop-in (รายละเอียดการตัดสินใจ → [ADR-0003](adr/0003-intent-matching.md)):

1. **Rule-based + fuzzy hybrid (ตอนนี้)** — normalize + strip particles + newmm tokenize → exact phrase containment (longest-match-wins ข้าม intent) → RapidFuzz hybrid (`partial_ratio` เมื่อ input ยาวกว่า phrase, `ratio` เมื่อสั้นกว่า/เท่ากับ) ≥ 82 (gated +10) → UNKNOWN. มี **extendable-stem guard** (ADR-0003) ค้ำ: phrase ที่เป็น prefix ของ phrase ยาวกว่าใน intent อื่น (เช่น `วัดความดัน`) ถ้า input มี residue ไม่รู้จักต่อท้าย → UNKNOWN, ถ่ายทอดถึง phrase ที่ลงท้ายด้วย stem, fuzzy ใช้ whole-input `ratio` ที่ threshold+10. Deterministic, ~ms, test เป็นตารางได้, พอสำหรับ 9 intents ที่ phrase space ยังเล็ก
2. **Embedding similarity (ถัดไป)** — encode phrases ใน registry ด้วย multilingual sentence embedding (เช่น model ตระกูล multilingual-MiniLM) → cosine similarity + threshold เดิม ในฐานะ implementation ใหม่ของ `IntentMatcher.match()` เดียวกัน; registry ยังเป็น intents.yaml เดิม (phrases กลายเป็น anchor examples) — ใช้เมื่อ intents โตจนเขียน synonym มือไม่ไหว หรือต้องการ paraphrase ที่ fuzzy string จับไม่ได้
3. **LLM NLU (roadmap)** — LLM ตีความ utterance เทียบ intent list + คืน structured output; รองรับ compound/contextual commands ("เปิดอีเคจีแล้ววัดความดันผู้ใหญ่") — ต้องแก้โจทย์ latency/cost/on-prem ก่อน

Invariant ทุกขั้น: contract `match(text) -> MatchResult`, confidence + threshold + UNKNOWN semantics และ **never-guess-press** คงเดิม — ขั้นที่สูงขึ้นเปลี่ยนแค่วิธีให้คะแนน ไม่เปลี่ยนกติกา

---

## 8. สิ่งที่ตัดออกจาก MVP + เหตุผล (บันทึกเป็น roadmap)

| ตัดออก | เหตุผล |
|---|---|
| AccessibilityService (กดปุ่มแอพอื่น) | permission/UX ซับซ้อน เสี่ยงกิน Sprint ทั้งอัน; เดโม่ในแอพตัวเองพิสูจน์ E2E ได้ครบแล้ว → roadmap ตัวแรก |
| Wake word | ต้องมี always-on listening + engine เพิ่ม; push-to-talk ตัด false trigger หมด |
| Streaming STT | เพิ่ม protocol/state complexity มาก; utterance สั้น 1-3s แบบ batch อยู่ใน latency budget แล้ว |
| On-device SpeechRecognizer fallback | mic contention กับ AudioRecord + th-TH มักวิ่ง cloud — ขัด story "backend ใน Docker คือพระเอก" → [ADR-0003](adr/0003-intent-matching.md) |
| Embedding/LLM NLU | rule-based พอสำหรับ 9 intents; upgrade path เตรียมไว้แล้ว (ข้อ 7) |
| Multi-language | โจทย์คือภาษาไทย; ภาษาอื่นเพิ่ม test matrix โดยไม่เพิ่มคุณค่าเดโม่ |
| Auth/TLS | LAN demo เท่านั้น; cleartext จำกัดวงผ่าน networkSecurityConfig; production ค่อยทำ |
| Cloud deploy | ขัด constraint — Docker-on-OrbStack local คือส่วนหนึ่งของสิ่งที่โชว์ |
| OpenAPI codegen | surface เล็ก (3 endpoints) เขียน client มือถูกกว่า maintain toolchain; commit spec เป็นเอกสารแทน |

Scope rule (PM ถือ): ฟีเจอร์ใหม่ใดๆ ต้องระบุว่าไปแทนที่งาน MVP ชิ้นไหน
