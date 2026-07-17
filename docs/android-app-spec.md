# Android App Spec — Voice-Controlled Patient Monitor Mock (v2, Sprint 1–3)

สเปคสำหรับ fe agent เขียนแอพได้ทันที. อ้างอิง DECISION ADDENDUM 2026-07-17 (target app = Patient Monitor) — ชื่อ endpoint / field / target ห้ามเพี้ยน.

- Stack: Kotlin 2.x + Jetpack Compose, single activity (`MainActivity`), minSdk 26 / targetSdk 35
- **Tablet, landscape orientation เท่านั้น** — lock ด้วย `android:screenOrientation="landscape"` (ตัวเครื่องจริงเป็นแท็บเล็ตแนวนอน)
- ไม่มี VAD, ไม่มี auto-stop, ไม่มี wake word — push-to-talk ล้วนๆ
- Backend: `voice-api` (FastAPI) — ดู API contract §5
- **ภาพอ้างอิงหน้าจอเป้าหมาย (ต้องเลียนแบบ layout):** [android-ui-ref/S__35872773.jpg](android-ui-ref/S__35872773.jpg) — แอพ Patient Vital Signs Monitor จริงของทีม (v.12062026) บนแท็บเล็ต Android
- Use case: บุคลากรการแพทย์มือไม่ว่าง (ใส่ถุงมือ/ทำหัตถการ) สั่งเครื่องด้วยเสียงภาษาไทย

> **Disclaimer:** แอพนี้เป็น **MVP demo เพื่อพิสูจน์ feasibility เท่านั้น** — เป็น mock UI ไม่ต่อกับเซ็นเซอร์หรืออุปกรณ์การแพทย์จริง **ห้ามนำไปใช้งานทางคลินิก** (ดู §10 roadmap สำหรับการ integrate เข้าแอพ monitor จริง)

## 1. หน้า Demo — mock UI ของเครื่อง monitor

หน้าหลักคือ **mock UI เลียนแบบหน้าจอเครื่อง monitor ตามรูปอ้างอิง** — โทนมืด (พื้นดำ/เทาเข้ม) ไม่มีข้อมูลจริง: waveform เป็น placeholder, ค่า vital ว่างหรือ mock. เป้าหมายคือให้เสียง "กดปุ่ม" คอลัมน์ขวาได้เหมือนนิ้วกด.

### 1.1 ASCII mockup (landscape)

```
┌────────────────────────────────────────────────────────────────────────────────────┐
│ 17/07/2026 │  Adult  │ BT NotConnect │ WIFI Connected │ v.12062026    [● Health][⚙] │ ← top status bar + voice chips
├──────────────────────────────────────────────┬──────────────────────┬──────────────┤
│ SpO2/PR                                      │ NIBP(mmHg)  ⏱ 14:05  │  Start BP    │
│                                              │      --- / ---       │   Adult      │
│         (waveform placeholder — พื้นดำ        ├──────────────────────┼──────────────┤
│          แบ่ง 3 แถวด้วยเส้นเทาบางๆ)            │ HR(bpm)        /min  │  Start BP    │
│                                              │        ---           │  Adult Fat   │
│ ────────────────────────────────────────────  ├──────────────────────┼──────────────┤
│                                              │ SpO2(%)              │  Start BP    │
│                                              │        ---           │   Teen       │
│                                              ├──────────────────────┼──────────────┤
│ ────────────────────────────────────────────  │ awRR(bpm)      /min  │  Start BP    │
│                                              │        ---           │   InFant     │
│                                              ├──────────────────────┼──────────────┤
│                                              │ T(°C)                │  Cuff Size   │
│   transcript: "วัดความดันผู้ใหญ่"              │        ---           ├──────────────┤
│   intent: START_BP_ADULT                     │                      │   RR ON      │
│   conf: 1.00   1250 ms          (overlay)    │                      ├──────────────┤
│                                              │                      │   EKG ON     │
│                                     ┌──────┐ │                      ├──────────────┤
│                          [Replay]   │ 🎤PTT │ │                      │    O2S       │
│                                     └──────┘ │                      ├──────────────┤
│                                       (FAB)  │                      │ ██ OFF ██    │ ← แดง
├──────────────────────────────────────────────┴──────────────────────┴──────────────┤
│  [👤]  [🖵]  [☀]  [🔊]  [🔧]  [🔔]              60c152992650b9b3        00:02:40      │ ← bottom toolbar (placeholder)
└────────────────────────────────────────────────────────────────────────────────────┘
```

### 1.2 Top status bar
แถบเดียวเรียงซ้าย→ขวา (mock ค่าคงที่ ยกเว้นวันที่ใช้วันจริงได้):
- **วันที่** เช่น `17/07/2026`
- **โหมด** `Adult` (ค่าคงที่ — ตรง default mode ของเครื่องจริง)
- **BT status chip**: `BT NotConnect` ตัวอักษรแดง (mock)
- **WIFI status chip**: `WIFI Connected` ตัวอักษรเขียว (mock)
- **เวอร์ชัน** `v.12062026` (mock ตามรูป)
- ขวาสุด (voice layer เพิ่มจากเครื่องจริง): **backend health chip** (§3.3) + ไอคอน **Settings** (§3.5)

### 1.3 พื้นที่ waveform (ซ้าย, กินพื้นที่ใหญ่สุด)
- `Box` พื้นดำ + label `SpO2/PR` มุมซ้ายบน (ตัวอักษรขาว)
- แบ่ง 3 แถวด้วยเส้น divider เทาบางแนวนอน (ตามรูป) — **ไม่ต้องวาดกราฟจริง** เป็น placeholder ล้วน

### 1.4 คอลัมน์ vital tiles (กลางขวา, บนลงล่าง)
แต่ละ tile: พื้นดำ ขอบเทา, label สีประจำค่า, ค่าเป็น `---` หรือ mock:

| tile | label | สี label | หมายเหตุ |
|---|---|---|---|
| NIBP | `NIBP(mmHg)` | แดง | ค่าเป็น `--- / ---`; มีไอคอนนาฬิกา + เวลา mock มุมขวาบน; tile นี้แสดงสถานะ "กำลังวัด..." เมื่อสั่ง Start BP (§4) |
| HR | `HR(bpm)` + `/min` | เขียว | ค่าว่าง `---` |
| SpO2 | `SpO2(%)` | ฟ้า (cyan) | ค่าว่าง `---` |
| awRR | `awRR(bpm)` + `/min` | เหลือง | ค่าว่าง `---` |
| T | `T(°C)` | ส้ม | ค่าว่าง `---` |

### 1.5 คอลัมน์ปุ่มขวาสุด (บนลงล่าง — 9 ปุ่มตามรูป)
ปุ่มเทา ตัวอักษรขาว ขนาดใหญ่กดง่าย ยกเว้น OFF พื้นแดง:

1. `Start BP` / `Adult` (2 บรรทัด)
2. `Start BP` / `Adult Fat`
3. `Start BP` / `Teen`
4. `Start BP` / `InFant`
5. `Cuff Size`
6. `RR ON` — toggle: label สลับ `RR ON` ↔ `RR OFF`
7. `EKG ON` — toggle: label สลับ `EKG ON` ↔ `EKG OFF`
8. `O2S` — toggle: มี state on/off (แสดงด้วยสี/label `O2S ON`↔`O2S OFF`)
9. `OFF` — **พื้นแดง** ปุ่มปิดเครื่อง (อันตราย — ต้อง confirm เสมอ §4.2)

ทุกปุ่มกดด้วยนิ้วได้ปกติ และ **CommandDispatcher ต้องยิง onClick callback เดียวกัน** กับที่นิ้วกด — ไม่ทำ logic ซ้ำสองทาง.

### 1.6 Bottom toolbar
Placeholder ล้วน: แถวไอคอน patient / display / brightness / volume / wrench / alarm + serial mock (`60c152992650b9b3`) + timer mock (`00:02:40`). กดแล้วไม่ต้องทำอะไร (หรือ toast "ยังไม่รองรับ") — ไม่มี voice intent ชี้มาที่แถบนี้.

## 2. หน้า Settings

ฟิลด์เดียว — **Base URL** (text field + ปุ่ม Save, persist ด้วย SharedPreferences/DataStore, default `http://127.0.0.1:8000`). เปิดจากไอคอน ⚙ บน top bar.

## 3. Voice layer (ทับบนหน้า mock)

### 3.1 Mic PTT (push-to-talk FAB)
- **FAB ใหญ่** ลอยเหนือพื้นที่ waveform มุมล่าง (ไม่บังปุ่มคอลัมน์ขวา/vital tiles) ใช้ `pointerInput`/`detectTapGestures(onPress = ...)`:
  - **กดค้าง** → เริ่มอัดด้วย AudioRecord (§6), เปลี่ยน state เป็น "กำลังฟัง..." (สีแดง/pulse)
  - **ปล่อย** → หยุดอัด → ห่อ PCM เป็น WAV → POST `/v1/command` (§5)
- ถ้ายังไม่ได้ permission `RECORD_AUDIO` → ขอ runtime permission ก่อน ไม่เริ่มอัด
- ระหว่างรอ response → loading state, disable PTT (กันอัดซ้อน)
- อัดสั้นเกิน (< ~300ms) → ทิ้ง ไม่ส่ง แสดง "สั้นเกินไป ลองใหม่"

### 3.2 Result overlay (transcript/intent/confidence/latency)
- แผงโปร่งแสงเล็กๆ ทับบนพื้นที่ waveform (ไม่บัง layout เครื่อง) แสดงผล request ล่าสุด: `transcript`, `intent`, `confidence` (2 ตำแหน่ง), `timings_ms.total` (+ แตก `stt` ได้)
- Auto-hide ได้หลังไม่กี่วินาที หรือคงไว้จน request ถัดไป — เลือกแบบที่อ่านง่ายบนเวที
- `intent == "UNKNOWN"` → ดู §4.4

### 3.3 Backend health chip
- บน top bar ขวา: จุดสี + ข้อความสั้น
- Poll `GET /v1/healthz` ทุก **10 วินาที** (coroutine + `while(isActive) { ...; delay(10_000) }` ผูก lifecycle)
- เขียว = HTTP 200 และ `warm == true`; เหลือง = 200 แต่ `warm == false` ("กำลังโหลดโมเดล"); แดง = ต่อไม่ได้/timeout/non-200
- แสดง `engine`/`model` จาก response ใน tooltip/ใต้ chip ได้ (nice-to-have; stub mode field `model` รายงาน `"stub"`)

### 3.4 Replay button
- ปุ่มเล็กข้าง PTT FAB: ส่ง **golden WAV** ที่ bundle ใน `assets/golden.wav` (Sprint 1 fixture ชั่วคราว, Sprint 2 อัดเสียงจริง "วัดความดันผู้ใหญ่")
- อ่านจาก assets → POST `/v1/command` เส้นทางเดียวกับ PTT ทุกประการ — backup สำหรับห้องเสียงดังวัน demo

### 3.5 Settings entry
- ไอคอน ⚙ บน top bar → หน้า Settings (§2)

## 4. CommandDispatcher

รับ `action {type, target, confirm}` แล้วยิง callback เดียวกับที่ UI ใช้เมื่อนิ้วกด:

```kotlin
data class Action(val type: String, val target: String?, val confirm: Boolean = false)

fun dispatch(action: Action) {
    // Generic confirm gate: any action with confirm=true must show a
    // confirmation dialog before the actual callback fires (see §4.2).
    val run: () -> Unit = when (action.type to action.target) {
        "PRESS" to "start_bp_adult"     -> ::onStartBpAdult
        "PRESS" to "start_bp_adult_fat" -> ::onStartBpAdultFat
        "PRESS" to "start_bp_teen"      -> ::onStartBpTeen
        "PRESS" to "start_bp_infant"    -> ::onStartBpInfant
        "PRESS" to "cuff_size"          -> ::onCuffSize
        "TOGGLE" to "rr"                -> ::onRrToggle
        "TOGGLE" to "ekg"               -> ::onEkgToggle
        "TOGGLE" to "o2s"               -> ::onO2sToggle
        "PRESS" to "power_off"          -> ::onPowerOff   // confirm=true from backend
        "NONE" to null                  -> { showUnknown(); return }  // never guess-press
        else                            -> { showUnsupported(action); return }
    }
    if (action.confirm) showConfirmDialog(action, onConfirm = run) else run()
}
```

### 4.1 Mapping table (source of truth = `backend/intents.yaml`)

| intent | action.type | action.target | confirm | composable / ผลบนจอ |
|---|---|---|---|---|
| START_BP_ADULT | PRESS | `start_bp_adult` | — | ปุ่ม "Start BP Adult" → pressed animation 400ms (scale/glow) + NIBP tile ขึ้นสถานะ **"กำลังวัด..."** (mock — แสดงค้างไว้ ~5s แล้วกลับเป็น `--- / ---` หรือโชว์ค่า mock) |
| START_BP_ADULT_FAT | PRESS | `start_bp_adult_fat` | — | ปุ่ม "Start BP Adult Fat" → เหมือนกัน |
| START_BP_TEEN | PRESS | `start_bp_teen` | — | ปุ่ม "Start BP Teen" → เหมือนกัน |
| START_BP_INFANT | PRESS | `start_bp_infant` | — | ปุ่ม "Start BP InFant" → เหมือนกัน |
| PRESS_CUFF_SIZE | PRESS | `cuff_size` | — | เปิด **dialog เลือกขนาด cuff (mock)** — list ขนาดให้เลือก/ปิดได้ ไม่มีผลจริง |
| TOGGLE_RR | TOGGLE | `rr` | — | ปุ่ม RR toggle สถานะ ON↔OFF (label + สีเปลี่ยน) |
| TOGGLE_EKG | TOGGLE | `ekg` | — | ปุ่ม EKG toggle สถานะ ON↔OFF |
| TOGGLE_O2S | TOGGLE | `o2s` | — | ปุ่ม O2S toggle สถานะ ON↔OFF |
| POWER_OFF | PRESS | `power_off` | **true** | **confirmation dialog "ยืนยันปิดเครื่อง?"** (§4.2) — กดยืนยันแล้วจอ mock "ดับ" (overlay ดำเต็มจอ) 2 วินาที แล้วกลับมา |
| UNKNOWN | NONE | `null` | — | ไม่ทำอะไร + snackbar (§4.4) |

### 4.2 action.confirm handling (ทั่วไป)
- `action.confirm` เป็น optional bool จาก backend (default `false`, additive field — parse แบบ tolerant: ไม่มี field = false)
- **กติกาทั่วไป:** ทุก action ที่ `confirm == true` ต้องแสดง confirmation dialog ก่อน แล้วค่อยยิง callback เมื่อผู้ใช้กดยืนยัน — dispatcher ทำเป็น gate กลาง ไม่ hardcode per-target
- ตอนนี้มี target เดียวที่ confirm คือ `power_off` → dialog ข้อความ **"ยืนยันปิดเครื่อง?"** ปุ่ม [ยืนยัน] / [ยกเลิก]
  - ยืนยัน → overlay ดำเต็มจอ (จอ mock ดับ) 2 วินาที → กลับสู่หน้า monitor ปกติ
  - ยกเลิก → ปิด dialog เฉยๆ ไม่ทำอะไร
- นิ้วกดปุ่ม OFF ตรงๆ ก็ต้องผ่าน dialog เดียวกัน (callback เดียวกัน)

### 4.3 Toggle semantics
- Backend ส่ง `TOGGLE` เดียวไม่ว่าผู้ใช้พูด "เปิด" หรือ "ปิด" (เช่น "เปิดอีเคจี"/"ปิดอีเคจี" → `TOGGLE_EKG` ทั้งคู่) — client แค่สลับ state ปัจจุบัน ไม่ต้องตีความทิศทาง

### 4.4 UNKNOWN
- `intent == "UNKNOWN"` (`action = {"type":"NONE","target":null}`) → **snackbar: "ไม่เข้าใจคำสั่ง กรุณาระบุ เช่น วัดความดันทารก"** + แสดง transcript ที่ได้ยินใน overlay — **ห้ามกดปุ่มใดๆ** (never guess-press)
- Case สำคัญโดยเจตนา: ผู้ใช้พูด "วัดความดันเด็ก" เฉยๆ → backend ตอบ UNKNOWN (กำกวม Teen/Infant — แรงบีบ cuff ต่างกัน เดาผิดอันตราย) → snackbar นี้คือกลไก "ถามให้ระบุ"

## 5. Network: OkHttp

### 5.1 Client + request

- OkHttp client เดียว (singleton), **timeout 15s** (connect/read/write/call ทั้งหมด)
- Base URL อ่านจาก Settings ทุกครั้งที่ยิง

```kotlin
val client = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .callTimeout(15, TimeUnit.SECONDS)
    .build()

// POST /v1/command — multipart/form-data, field name MUST be "audio"
val body = MultipartBody.Builder().setType(MultipartBody.FORM)
    .addFormDataPart("audio", "speech.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
    .build()
val request = Request.Builder().url("$baseUrl/v1/command").post(body).build()
```

Response 200 (parse ด้วย kotlinx.serialization หรือ Moshi — ต้อง tolerant ต่อ field เพิ่ม เช่น `action.confirm`):

```json
{
  "request_id": "<uuid>",
  "transcript": "วัดความดันผู้ใหญ่",
  "intent": "START_BP_ADULT",
  "action": {"type": "PRESS", "target": "start_bp_adult"},
  "confidence": 1.0,
  "timings_ms": {"stt": 1200, "intent": 4, "total": 1250}
}
```

ตัวอย่าง POWER_OFF (มี `confirm`):

```json
{
  "intent": "POWER_OFF",
  "action": {"type": "PRESS", "target": "power_off", "confirm": true},
  "confidence": 1.0
}
```

Endpoint อื่นที่แอพใช้: `GET /v1/healthz` → `{"status":"ok","engine":"whisper","model":"small","warm":true}` (stub mode รายงาน `model: "stub"`). (`POST /v1/command/text` มีไว้ให้ QA — แอพไม่เรียก.)

### 5.2 Error handling

Error body ทุก path จาก backend มีรูปเดียว:

```json
{"error": {"code": "INVALID_AUDIO", "message": "expected 16kHz mono PCM16 WAV <= 10s"}}
```

codes ที่รู้จัก: `MISSING_AUDIO_FIELD`, `INVALID_AUDIO`, `INVALID_TEXT`, `MODEL_NOT_READY`. Client parse `error.code`/`error.message` เพื่อ log + เลือกข้อความ UX; parse ไม่ได้ก็ fallback ตาม HTTP status.

| กรณี | เงื่อนไข | UX |
|---|---|---|
| สำเร็จ + intent รู้จัก | 200, `action.type != "NONE"` | dispatch action (ผ่าน confirm gate ถ้ามี) + อัพเดต overlay |
| ไม่เข้าใจคำสั่ง | 200, `intent == "UNKNOWN"` | snackbar §4.4, ไม่กดปุ่ม |
| โมเดลยังไม่พร้อม | HTTP 503, code `MODEL_NOT_READY` | "ระบบกำลังเตรียมโมเดล รอสักครู่" (chip ควรเหลืองอยู่แล้ว) |
| ไฟล์เสีย | HTTP 400, code `INVALID_AUDIO`/`MISSING_AUDIO_FIELD` | "ส่งเสียงไม่สำเร็จ ลองอัดใหม่" |
| ต่อไม่ได้ / timeout | IOException / call timeout | "เชื่อมต่อ backend ไม่ได้ — เช็ค network / Base URL ใน Settings" |
| target ไม่รู้จัก | 200 แต่ dispatcher map ไม่ได้ | log warning + "คำสั่งนี้ยังไม่รองรับ", ไม่ crash |

ทุก error ห้าม crash, ห้ามกดปุ่ม, และปลด loading state ของ PTT เสมอ (`finally`).

## 6. Audio: AudioRecord config + WAV wrapping

```kotlin
// Recording config — MUST match backend expectation: 16kHz mono PCM16
const val SAMPLE_RATE = 16_000
const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
val recorder = AudioRecord(
    MediaRecorder.AudioSource.MIC,
    SAMPLE_RATE, CHANNEL, ENCODING,
    maxOf(minBuf, SAMPLE_RATE * 2 /* >= 1s headroom */)
)
```

- อัดบน background thread/coroutine (`Dispatchers.IO`): loop `read()` ลง `ByteArrayOutputStream` จนปล่อยปุ่ม
- Backend validate จริง: WAV ต้อง 16kHz mono PCM16 และ **ยาวไม่เกิน 10s** ไม่งั้น 400 `INVALID_AUDIO` — client ควร cap การอัดที่ ~10s (ตัด + ส่งเท่าที่มี หรือแจ้ง "ยาวเกินไป")
- ปล่อยปุ่ม → `stop()` + `release()` → ห่อ PCM เป็น WAV **client-side**:

```kotlin
// Standard 44-byte RIFF/WAVE header for PCM16 mono 16kHz
fun pcmToWav(pcm: ByteArray, sampleRate: Int = 16_000, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
    val byteRate = sampleRate * channels * bitsPerSample / 8
    val blockAlign = channels * bitsPerSample / 8
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16)          // PCM chunk size
        putShort(1); putShort(channels.toShort())      // audioFormat=1 (PCM)
        putInt(sampleRate); putInt(byteRate)
        putShort(blockAlign.toShort()); putShort(bitsPerSample.toShort())
        put("data".toByteArray()); putInt(pcm.size)
    }
    return header.array() + pcm
}
```

## 7. Permissions + network security

`AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.INTERNET" />
```

- `RECORD_AUDIO` เป็น **runtime permission** — ขอเมื่อกด PTT ครั้งแรก; ถ้าปฏิเสธถาวร → แสดงคำอธิบาย + ปุ่มไปหน้า app settings
- Activity lock landscape: `android:screenOrientation="landscape"` (+ `android:resizeableActivity="false"` ได้ถ้าจำเป็น)
- Cleartext HTTP อนุญาต **เฉพาะ LAN** ผ่าน `networkSecurityConfig` (targetSdk 35 block cleartext by default):

```xml
<!-- res/xml/network_security_config.xml -->
<network-security-config>
    <base-config cleartextTrafficPermitted="false" />
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
        <domain includeSubdomains="false">10.0.2.2</domain>
        <!-- LAN IP of the Mac running OrbStack — update to match demo network -->
        <domain includeSubdomains="false">192.168.1.100</domain>
    </domain-config>
</network-security-config>
```

```xml
<application android:networkSecurityConfig="@xml/network_security_config" ... />
```

หมายเหตุ: ถ้า IP ของ Mac เปลี่ยน ต้องอัพเดตไฟล์นี้แล้ว build ใหม่ — จดไว้ใน demo checklist. (ทางเลือกที่ไม่ต้อง rebuild คือใช้ path USB/`adb reverse` ซึ่ง whitelist `127.0.0.1` ไว้แล้ว.)

## 8. Network paths — 3 ทาง (ซ้อมทุกทางก่อน demo)

| # | Path | Base URL ในแอพ | วิธีตั้งค่า |
|---|---|---|---|
| 1 | Wi-Fi/hotspot วงเดียวกัน | `http://<Mac-IP>:8000` | แท็บเล็ต + Mac ต่อ Wi-Fi เดียวกัน; OrbStack publish port 8000 บน host อยู่แล้ว; หา IP ด้วย `ipconfig getifaddr en0`; เพิ่ม IP นั้นใน networkSecurityConfig |
| 2 | USB + adb reverse (**backup หลัก**) | `http://127.0.0.1:8000` | เสียบ USB + USB debugging → `adb reverse tcp:8000 tcp:8000` → port 8000 บนเครื่อง forward เข้า Mac; ไม่พึ่ง Wi-Fi เลย |
| 3 | Emulator | `http://10.0.2.2:8000` | `10.0.2.2` = loopback ของ host จากใน emulator; ใช้ได้ทันทีไม่ต้องตั้งอะไรเพิ่ม |

ทุก path ยืนยันด้วย health chip เขียว (หรือ `curl http://<base>/v1/healthz`) ก่อนพูดคำสั่งแรก.

## 9. Definition of Done (ต่อ feature)

- Build ผ่านด้วย `./gradlew assembleDebug` (headless)
- Manual E2E ผ่านอย่างน้อย 1 network path กับ backend stub (`make up-stub` — stub ตอบ canned transcript "วัดความดันผู้ใหญ่" → คาด `START_BP_ADULT`)
- Unit test สำหรับ logic ที่ testable ได้ (WAV header, dispatcher mapping รวม confirm gate, response parsing รวม `error` shape และ `action.confirm`)
- ผ่าน review + เอกสารอัพเดตถ้า contract เปลี่ยน
- Branch ตามรูปแบบ `feature/fe-<desc>` (ดู docs/git-workflow.md)

## 10. Roadmap: integrate เข้าแอพ monitor จริง (post-MVP)

MVP นี้เป็นแอพ demo แยกต่างหากที่ mock หน้าจอ — ขั้นถัดไปมี 2 ทางเลือกให้ตัดสินหลัง demo ผ่าน:

1. **Voice module / SDK (ทางหลักที่แนะนำ):** แยก voice layer (PTT + AudioRecord/WAV + OkHttp client + CommandDispatcher interface) เป็น Android library module ให้ทีมแอพ monitor จริง embed แล้ว bind `dispatch(action)` เข้ากับ callback ปุ่มจริงของเขา — contract action `{type, target, confirm}` ออกแบบให้เป็น interface กลางอยู่แล้ว
2. **AccessibilityService:** แอพ voice แยกตัวควบคุมแอพ monitor จริงผ่าน accessibility API (หา node ปุ่มแล้ว performClick) — ไม่ต้องแก้โค้ดแอพเดิม แต่เปราะต่อ layout เปลี่ยน + ต้องขอ permission พิเศษ + ข้อพิจารณาด้าน compliance สูงกว่า — เก็บเป็น fallback

ก่อน integrate จริงต้องมี: benchmark accuracy/latency ภาษาไทยในสภาพห้องจริง (Sprint 2), review ด้าน safety สำหรับคำสั่งอันตราย (ขยาย confirm list), และการตัดสินใจด้าน regulatory.

> **Disclaimer (ย้ำ):** ทั้งหมดใน spec นี้คือ MVP demo เพื่อพิสูจน์ feasibility ของ voice-to-button ภาษาไทยเท่านั้น — **ไม่ใช่เครื่องมือทางการแพทย์ ห้ามใช้กับผู้ป่วยจริงหรือใช้งานทางคลินิกทุกกรณี** จนกว่าจะผ่านกระบวนการ safety/regulatory ที่เหมาะสม.
