# ADR-0006: In-app custom command mapping (exact-match alias layer + region gesture injection)

วันที่: 2026-07-22 · สถานะ: Accepted

## บริบท

ทีมขอฟีเจอร์ให้ผู้ใช้ผูกคำพูดของตัวเองได้จากหน้าแอพ ("เลือกพื้นที่ แล้วใส่คำสั่งเสียง") 2 แบบ:
(1) ผูกกับ**ปุ่ม** 1 ใน 9 ปุ่ม และ (2) **วาดพื้นที่สี่เหลี่ยมเองที่ไหนก็ได้บนจอ** แล้วเลือกท่าทาง
แบบ touch event (แตะ / แตะสองครั้ง / กดค้าง) — พูดแล้วแอพ "จิ้มจอแทนนิ้ว" ตรงพื้นที่นั้น
โดยไม่ต้องแก้ `intents.yaml` / build ใหม่ และต้องทำงานเหมือนกันทั้ง flavor `cloud` และ `onDevice`
ข้อจำกัด: ห้ามกระทบ backend, ห้ามแก้ API contract (sa เป็นเจ้าของ), และห้ามลดหลักประกัน
never-guess-press (ADR-0003/0004) ลงแม้แต่น้อย

## การตัดสินใจ

### 1) Alias layer ฝั่ง client แบบ exact-match — วางทับ*ผลลัพธ์*ของ engine ไม่แตะตัว matcher

1. หลัง `engine.recognize()` คืนผลสำเร็จ → normalize transcript ด้วย pipeline เดียวกับ matcher
   (`ThaiText.normalizeInput` — ตัด particle ครับ/ค่ะ/หน่อย, ตัดช่องว่าง, lowercase)
2. ถ้าข้อความที่ normalize แล้ว**เท่ากับวลี custom แบบทั้งประโยคเป๊ะ** (whole-string equality —
   ไม่ fuzzy, ไม่ substring) → ทำตาม binding ของวลีนั้น confidence = 1.0 — **custom ชนะผล engine**
   (ผู้ใช้ระบุ mapping เองชัดเจนกว่าการคาดเดาของระบบ):
   - **button binding** → dispatch action จาก `IntentCatalog` (mirror ของ contract ทั้ง 9 intents)
     ผ่าน CommandDispatcher เดิม — **confirm flag คงเดิมผ่าน catalog** (`POWER_OFF` ยัง
     confirm=true), overlay + TTS อ่านทวนตามเส้นทางปกติ
   - **region binding** → **ไม่ผ่าน dispatcher** — ปล่อย gesture-injection event
     (จุดกลางพื้นที่ + ท่าทาง) ให้ Activity ฉีด touch event จริง; overlay แสดง
     `"<label> (<ท่าทาง>)"`, TTS อ่าน "<ท่าทาง> <label>" (เช่น "กดค้าง พื้นที่ 1")
3. ไม่ตรง → ผลของ engine ผ่านต่อไปตามเดิมโดยไม่ถูกแตะ (UNKNOWN ยังเป็น UNKNOWN)

### 2) Region binding = ฉีด MotionEvent จริงในหน้าต่างแอพตัวเอง (ไม่ใช่ AccessibilityService)

สังเคราะห์ `MotionEvent` แล้ว dispatch เข้า `window.decorView` ของแอพเองบน main thread —
TAP (DOWN→UP), DOUBLE_TAP (2 จังหวะภายใน doubleTapTimeout), LONG_PRESS (กดเกิน
longPressTimeout) — UI ใต้ตำแหน่งนั้นตอบสนอง**เหมือนโดนนิ้วกดจริงทุกประการ** รวมกติกา
ของมันเอง (จิ้มโดนปุ่ม OFF ก็ยังขึ้น confirm dialog) พร้อมวงแหวน feedback แสดงจุดที่ฉีด
ให้ผู้ชม demo เห็น ว่า "นิ้วเสียง" กดตรงไหน

**Injection guard (safety-first):** ห้ามฉีด gesture ขณะมี dialog ใดๆ ค้าง
(confirm / cuff size / settings) / จอกำลังดับ (power-off blackout) /
อยู่ใน mapping mode — แจ้ง
"ปิดกล่องโต้ตอบก่อน แล้วลองใหม่" แทน กัน gesture ตกใส่ dialog/สถานะที่ผู้ใช้ไม่ได้เล็งไว้
(เมื่อถูก block จะไม่อัพเดต overlay/ไม่พูดทวนด้วย — ห้ามแสดงเหมือนคำสั่งทำงานแล้ว)

กติกา guard เป็น pure function เดียว (`InjectionGuard`, มี unit test) และถูกเช็ค **2 ชั้น**:
ตอน ViewModel ปล่อย event และ **ก่อน dispatch MotionEvent ทุกตัว** ใน Activity — เพราะ
gesture หนึ่งกินเวลาได้ถึง ~800ms (long press) ระหว่างนั้น dialog อาจเด้งขึ้น: ถ้าเกิดขึ้น
กลางทาง กดที่ค้างอยู่จะถูกจบด้วย ACTION_CANCEL แทน UP (ข้อจำกัดที่ยอมรับ: double tap
ที่ tap แรกลงไปแล้ว ยกเลิกได้เฉพาะ tap ที่สอง — หน้าต่างเสี่ยงแค่ ~80ms)

**ฐานพิกัดเดียวกันทั้งวาดและฉีด:** พื้นที่เก็บเป็นสัดส่วนของ **Compose root** และตอนฉีด
แปลงเป็นพิกัด window ผ่าน `LayoutCoordinates.localToWindow` ใน Compose เอง — ไม่คำนวณ
จากขนาด decorView (บน Android 8–14 ที่มี navigation bar decor ใหญ่กว่า content
จุดฉีดจะคลาดจนเสี่ยงกดผิดปุ่ม)

### 3) Validation ตอน save (pure logic, unit-tested — ใช้ทั้ง 2 binding)

ปฏิเสธวลีสั้นเกิน (<2 ตัวอักษรหลัง normalize), วลีกำกวมทางการแพทย์ (กติกา ADR-0004),
วลีชน builtin ของปุ่มอื่น, วลีซ้ำ builtin ของปุ่มเดียวกัน, วลีซ้ำ custom เดิม —
สำหรับ region binding วลีชน builtin ใดๆ ถูกปฏิเสธหมด

กติกากำกวมทางการแพทย์เป็น **class rule** ไม่ใช่แค่รายการตายตัว: วลีที่ normalize แล้วมี
คำกลุ่มความดัน (ความดัน/บีพี/bp) ร่วมกับ "เด็ก" โดย**ไม่มี**ตัวขยายชี้ชัด
(เด็กโต/เด็กเล็ก/ทารก/วัยรุ่น) → ปฏิเสธทั้งหมด (จับ variant เช่น "ความดันเด็ก",
"บีพีของเด็ก" ที่ blocklist ตายตัวจับไม่ได้) — นอกเหนือจากนั้นการผูกวลีเป็นการตัดสินใจ
explicit ของผู้ใช้ ระบบไม่เดาแทน

### 4) ที่เก็บและการจัดโค้ด

- SharedPreferences ต่อเครื่อง (JSON ผ่าน kotlinx-serialization) — ไม่เข้า git, ไม่ส่งไป backend:
  `CustomCommand` (วลี + binding แบบ one-of: `target` หรือ `regionId`) และ `SavedRegion`
  (id, label, พิกัด**เป็นสัดส่วน %** ของจอ, gesture) — ลบพื้นที่แล้ว**วลีของมันถูกลบตาม**
  (cascade); ปิด dialog พื้นที่ที่ยังไม่มีวลี → พื้นที่ถูกลบอัตโนมัติ (กัน region กำพร้า)
- ย้าย `ThaiText.kt`, `CompiledRegistry.kt`, `intents_compiled.json` จาก source set
  `onDevice` → `main` (ทั้ง 2 flavor ต้อง normalize input และรู้วลี builtin เพื่อเช็คชนกัน;
  package เดิม โค้ด onDevice compile ต่อได้ไม่แก้) + เพิ่ม `IntentCatalog`, `CustomCommands`
  (validate/match), `CustomCommandStore` และ mapping mode ใน UI (banner + highlight ปุ่ม +
  draw overlay + dialog ต่อปุ่ม/พื้นที่)

## ทางเลือกที่ตัดทิ้ง

1. **แก้ matcher โดยตรง (backend + `OnDeviceMatcher`)** — ตัดทิ้ง: ต้องแก้ 2 implementation
   (Python + Kotlin) ให้เหมือนกันตลอดเวลา, ยัด runtime state เข้า matcher ที่ออกแบบเป็น pure
   ต่อ registry คงที่, และทุกครั้งที่ผู้ใช้เพิ่มคำจะเสี่ยงกวนกติกา gating/guard
   ที่พิสูจน์แล้วด้วย test — ความเสี่ยงต่อ never-guess-press สูงเกินคุ้ม
2. **ส่ง custom phrases ไป backend (per-request field หรือ per-device registry)** — ตัดทิ้ง:
   ต้องแก้ API contract + backend (นอกขอบเขต และ contract คือ source of truth ของทุกฝ่าย),
   ใช้กับ flavor `onDevice` ไม่ได้อยู่ดี (ไม่มี backend), และเอา state รายเครื่องของผู้ใช้
   ไปผูกไว้ผิดชั้น — registry กลางควรเป็นของระบบ ไม่ใช่ของเครื่องใดเครื่องหนึ่ง
3. **AccessibilityService สำหรับฉีด gesture** — ตัดทิ้ง: ถูกตัดจาก MVP แล้ว (scope rule —
   ห้ามหยิบกลับเอง), ต้องให้ผู้ใช้เปิด permission ระดับระบบเอง, และพลังของมัน (ควบคุม*แอพอื่น*
   ได้ทั้งเครื่อง) เกินความจำเป็นของงานนี้ที่ฉีดในหน้าต่างตัวเองพอ — `dispatchTouchEvent`
   ในแอพเองได้ผลเท่ากันโดยไม่มี permission เพิ่ม; AccessibilityService ยังอยู่ roadmap
   สำหรับควบคุมแอพอื่น post-MVP
4. **ผูก region กับ Compose node/semantics แทนพิกัด** — ตัดทิ้ง: ต้องแตะทุก composable
   เพื่อฝัง id และผูกได้เฉพาะ element ที่เตรียมไว้ล่วงหน้า — ขัดโจทย์ "วาดพื้นที่*ที่ไหนก็ได้*"
   ส่วน rect เป็น % ของจอ + touch event จริง ใช้ได้กับ UI ใดๆ รวมของที่ยังไม่เกิด

## ผลลัพธ์และข้อจำกัด

- (+) ฟีเจอร์เหมือนกันเป๊ะทั้ง 2 flavor โดยเพิ่มโค้ดร่วมจุดเดียว (หลังรับ engine outcome)
- (+) **safety invariants ครบ**: matcher ทั้งสองฝั่งไม่ถูกแก้; alias ยิงเฉพาะ exact whole-input
  ของวลีที่ผู้ใช้ตั้งใจสร้างเอง; confirm gate คงเดิม (button ผ่าน catalog, region ผ่าน UI จริง
  ใต้จุดฉีด); วลีกำกวมการแพทย์ถูกบล็อคตั้งแต่ตอน save; injection guard กันฉีดขณะ dialog ค้าง
- (+) ไม่มีการเปลี่ยน API contract / backend แม้แต่บรรทัดเดียว
- (−) exact match เท่านั้น: STT ต้องถอดวลีตรงเป๊ะทั้งประโยค — วลีที่ถอดยากจะไม่ติด
  (จงใจ: ยอมไม่กด ดีกว่าเดาแล้วกดผิด)
- (−) per-device: ไม่ sync ข้ามเครื่อง — มาตรฐานกลางยังใช้ `intents.yaml`
  (วิธีที่ 3 ใน [command-config.md](../command-config.md))
- (−) region ผูกกับสัดส่วนจอ ไม่ใช่ตัว widget — layout เปลี่ยนแล้วผู้ใช้ต้องวาดใหม่
