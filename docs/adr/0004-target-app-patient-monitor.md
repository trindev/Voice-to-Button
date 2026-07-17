# ADR-0004: Target app = Patient Vital Signs Monitor (mock UI) + ชุดคำสั่ง 9 intents

## Status
Accepted — 2026-07-17

## Context
ผู้ใช้ส่งรูปแอพเป้าหมายจริงมาให้ทีม: **แอพ Patient Vital Signs Monitor บนแท็บเล็ต Android** (ผลิตภัณฑ์จริงของทีม, เวอร์ชัน v.12062026) — ดูภาพอ้างอิงที่ `docs/android-ui-ref/S__35872773.jpg` หน้าจอประกอบด้วย:

- Top bar: วันที่, โหมด **"Adult"**, สถานะ "BT NotConnect" (แดง), "WIFI Connected" (เขียว), เวอร์ชัน
- ซ้าย: พื้นที่กราฟ waveform SpO2/PR (จอดำ 3 แถว)
- กลางขวา: ช่องค่า vital sign: NIBP(mmHg) แดง, HR(bpm) เขียว, SpO2(%) ฟ้า, awRR(bpm) เหลือง, T(°C) ส้ม
- คอลัมน์ปุ่มขวาสุด (บนลงล่าง): **Start BP Adult, Start BP Adult Fat, Start BP Teen, Start BP InFant, Cuff Size, RR ON, EKG ON, O2S** และปุ่ม **OFF** สีแดงล่างสุด
- แถบล่าง: ไอคอน patient / display / brightness / volume / wrench / alarm + serial + timer

Use case จริง: **บุคลากรการแพทย์มือไม่ว่าง** (ใส่ถุงมือ / กำลังทำหัตถการ) ต้องสั่งเครื่องด้วยเสียงภาษาไทย

MVP เดิมใช้ demo screen ปุ่มสีสมมติ (RED/GREEN/BLUE/LIGHT/BACK) — ตอนนี้มี target จริงแล้ว จึงเปลี่ยนแอพ demo เป็น **mock UI เลียนแบบหน้าจอ monitor นี้** และเปลี่ยนชุดคำสั่งทั้งหมด

## Decision

### 1. แอพ demo = mock UI ของ Patient Monitor
- แอพ Sprint 1 ทำ mock UI เลียนแบบหน้าจอตามรูป — **ไม่ต้องมีข้อมูลจริง**: waveform เป็น placeholder, ช่องค่า vital ว่าง
- เสียงสั่ง "กดปุ่ม" ในคอลัมน์ขวาผ่าน CommandDispatcher เหมือนนิ้วกดจริง
- Post-MVP (roadmap): integrate เข้าแอพ monitor จริงเป็น **voice module / SDK** — seam `SttEngine` / `IntentMatcher` และ contract v1 ออกแบบไว้รองรับแล้ว

### 2. ชุดคำสั่ง 9 intents (แทน PRESS_RED/GREEN/BLUE, TOGGLE_LIGHT, GO_BACK ทั้งหมด)

| Intent | action | ตัวอย่าง phrases |
|---|---|---|
| `START_BP_ADULT` | `{type: PRESS, target: start_bp_adult}` | วัดความดันผู้ใหญ่, เริ่มวัดความดันผู้ใหญ่, วัดความดัน, เริ่มวัดความดัน, สตาร์ทบีพี, บีพีผู้ใหญ่, วัดความดันโหมดผู้ใหญ่ |
| `START_BP_ADULT_FAT` | `{type: PRESS, target: start_bp_adult_fat}` | วัดความดันผู้ใหญ่ตัวใหญ่, วัดความดันคนตัวใหญ่, วัดความดันผู้ใหญ่อ้วน, วัดความดันคนอ้วน, บีพีผู้ใหญ่ตัวใหญ่ |
| `START_BP_TEEN` | `{type: PRESS, target: start_bp_teen}` | วัดความดันวัยรุ่น, วัดความดันเด็กโต, บีพีวัยรุ่น, บีพีเด็กโต |
| `START_BP_INFANT` | `{type: PRESS, target: start_bp_infant}` | วัดความดันทารก, วัดความดันเด็กทารก, วัดความดันเด็กเล็ก, บีพีทารก, บีพีเด็กเล็ก |
| `PRESS_CUFF_SIZE` | `{type: PRESS, target: cuff_size}` | ขนาดคัฟ, เปลี่ยนขนาดคัฟ, ขนาดผ้าพันแขน, เปลี่ยนขนาดผ้าพันแขน, คัฟไซส์ |
| `TOGGLE_RR` | `{type: TOGGLE, target: rr}` | เปิดอาร์อาร์, ปิดอาร์อาร์, เปิดวัดการหายใจ, ปิดวัดการหายใจ, เปิดrr, ปิดrr |
| `TOGGLE_EKG` | `{type: TOGGLE, target: ekg}` | เปิดอีเคจี, ปิดอีเคจี, เปิดคลื่นไฟฟ้าหัวใจ, ปิดคลื่นไฟฟ้าหัวใจ, เปิดekg, ปิดekg |
| `TOGGLE_O2S` | `{type: TOGGLE, target: o2s}` | เปิดโอทูเอส, ปิดโอทูเอส, เปิดออกซิเจน, ปิดออกซิเจน, เปิดo2s, ปิดo2s |
| `POWER_OFF` | `{type: PRESS, target: power_off, confirm: true}` | ปิดเครื่อง, ปิดมอนิเตอร์, ปิดจอมอนิเตอร์ |

- `UNKNOWN` → `{type: NONE, target: null}` เหมือนเดิม
- `action.type` เหลือ enum: `PRESS | TOGGLE | NONE` (ตัด `NAVIGATE` ทิ้ง — ไม่มี GO_BACK แล้ว)
- phrases ต้องถูก normalize ด้วย pipeline เดียวกับ input ตอนโหลด registry (lowercase, ตัด space) — เพื่อให้ variant ปน Latin ที่ whisper อาจถอดมา เช่น "เปิด EKG" ยัง match ได้

### 3. "วัดความดัน" เฉยๆ = START_BP_ADULT (โดยเจตนา)
- เหตุผล: ตรงกับ **default mode "Adult"** ของเครื่องจริงตามรูป (top bar แสดง "Adult") — ผู้ใช้ที่พูดสั้นคาดหวังพฤติกรรม default เดียวกับการเดินไปกดปุ่มแรก
- **ข้อจำกัดที่ยอมรับ:** ถ้าผู้ป่วยตรงหน้าไม่ใช่ผู้ใหญ่แล้วผู้ใช้พูดสั้น ระบบจะเริ่มวัดโหมด Adult — mitigations: (1) แอพแสดง intent ที่ match ชัดเจนก่อน/ขณะทำงาน (2) โหมดอื่นต้องพูดระบุ (วัยรุ่น/ทารก/ตัวใหญ่) (3) ทบทวน default นี้อีกครั้งก่อน integrate แอพจริง

### 4. กติกาห้าม "วัดความดันเด็ก" กำกวม
- **ห้าม**ใส่ phrase "วัดความดันเด็ก" เฉยๆ ใน intent ใด — เพราะกำกวมระหว่าง Teen (เด็กโต) กับ Infant (ทารก) และ**ทางการแพทย์เดาผิดอันตราย: แรงบีบ cuff ต่างกัน**
- ผู้ใช้พูดสั้นแบบนี้ต้องได้ `UNKNOWN` แล้วแอพถามให้ระบุ (เด็กโต/วัยรุ่น หรือ ทารก) — เป็นการใช้หลัก **never-guess-press** ในบริบททางการแพทย์โดยตรง

### 5. POWER_OFF ต้อง confirm
- เพิ่ม field `action.confirm` (optional bool, default `false`) — **additive, ไม่ breaking**
- `confirm: true` = แอพต้องแสดง **confirmation dialog** ก่อนกดปุ่มจริง — ใช้กับ `POWER_OFF` (ปุ่มอันตราย: ปิดเครื่อง monitor ระหว่างใช้งาน)
- กติกา: intent ที่ `confirm: true` **ห้าม**แอพ execute โดยไม่ผ่าน dialog เด็ดขาด

### 6. ผลกระทบต่อ backend
- StubEngine เปลี่ยน canned transcript เป็น **"วัดความดันผู้ใหญ่"** → smoke/tests คาด `START_BP_ADULT`
- whisper `initial_prompt` ใหม่: `"วัดความดันผู้ใหญ่ ผู้ใหญ่ตัวใหญ่ วัยรุ่น ทารก ขนาดคัฟ เปิดอีเคจี ปิดอีเคจี อาร์อาร์ โอทูเอส ปิดเครื่อง"`
- Exact stage ต้องเป็น **longest-match-wins ข้ามทุก intent** (เพราะ "วัดความดัน" เป็น substring ของ "วัดความดันทารก") — ถ้า phrase ยาวสุดที่ contain มีความยาวเท่ากันแต่คนละ intent → `UNKNOWN` (ambiguous) — ดู ADR-0003

## Disclaimer (สำคัญ)
**MVP นี้เพื่อ demo feasibility เท่านั้น — ยังไม่ใช่การใช้งานทางคลินิก (not for clinical use)** แอพ demo เป็น mock UI ไม่เชื่อมกับอุปกรณ์วัดจริง การนำ voice control ไปใช้กับเครื่อง monitor จริงต้องผ่านการประเมินความปลอดภัย/มาตรฐานอุปกรณ์การแพทย์ต่างหาก

## Consequences
- (+) Demo เล่าเรื่องจริง: use case มือไม่ว่างในห้องทำหัตถการ ชัดกว่าปุ่มสีสมมติมาก
- (+) หลัก never-guess-press ได้ตัวอย่างเชิงคลินิกที่จับต้องได้ (Teen vs Infant cuff) — เป็นจุดขายบนเวที
- (+) `confirm` field เป็น additive — contract v1 ไม่ breaking
- (−) phrase space โตขึ้น (BP 4 โหมดคล้ายกันมาก) — matcher ต้อง longest-match-wins + corpus eval ต้องใช้วลีการแพทย์จริง
- (−) fe ต้องทำ mock UI monitor + confirmation dialog แทน demo screen เดิม (งาน Sprint 1/3 ใน project plan อัพเดตแล้ว)
- (−) default Adult ของ "วัดความดัน" เฉยๆ เป็น trade-off ที่ต้องทบทวนก่อนใช้กับแอพจริง

## Roadmap
Integrate เข้าแอพ Patient Monitor จริงเป็น voice module/SDK (post-MVP): แยก voice capture + API client เป็น library, map targets เข้าปุ่มจริงของแอพ, ทบทวน default/confirm policy กับทีมคลินิก
