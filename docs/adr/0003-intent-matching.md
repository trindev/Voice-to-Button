# ADR-0003: Intent matching = rule-based + fuzzy (ก่อน LLM), never-guess-press

## Status
Accepted — 2026-07-17

## Context
ต้อง map transcript ภาษาไทย → 1 ใน 9 intents ของแอพ Patient Monitor (START_BP_ADULT/ADULT_FAT/TEEN/INFANT, PRESS_CUFF_SIZE, TOGGLE_RR/EKG/O2S, POWER_OFF — ดู [ADR-0004](0004-target-app-patient-monitor.md)) หรือ UNKNOWN ภายใต้ core principle **"never guess-press"**: กดผิดปุ่มแย่กว่าไม่กด — ในบริบทการแพทย์ยิ่งสำคัญ (เช่น เลือกโหมด BP ผิด = แรงบีบ cuff ผิด) ภาษาพูดไทยมี particle ปน (ครับ ค่ะ หน่อย) และ STT อาจสะกดเพี้ยนเล็กน้อย ทางเลือก: rule-based+fuzzy, embedding similarity, LLM NLU, และ on-device SpeechRecognizer เป็น fallback

## Decision
Pipeline rule-based ใน `app/intent/` (`IntentMatcher.match(text) -> MatchResult`):

1. PyThaiNLP normalize + strip Thai particles (ครับ ค่ะ คะ นะ หน่อย ด้วย ที) — phrases ใน registry ถูก normalize ด้วย pipeline เดียวกันตอนโหลด (lowercase, ตัด space) เพื่อให้ variant ปน Latin เช่น "เปิด EKG" match ได้
2. newmm tokenize
3. exact phrase containment แบบ **longest-match-wins ข้ามทุก intent** — จำเป็นเพราะ phrase สั้นเป็น substring ของ phrase ยาวคนละ intent ได้ (เช่น "วัดความดัน" ⊂ "วัดความดันทารก"); ถ้า phrase ยาวสุดที่ contain มีความยาวเท่ากันแต่คนละ intent → **UNKNOWN** (ambiguous — never-guess-press)
4. fallback fuzzy **hybrid** ด้วย RapidFuzz: `fuzz.partial_ratio` เมื่อ input ยาวกว่า phrase, `fuzz.ratio` เมื่อ input สั้นกว่า/เท่ากับ phrase, เทียบกับ `fuzzy_threshold` (default 82, ตั้งใน intents.yaml); gated phrases ใช้ threshold+10
5. ไม่ผ่าน → **UNKNOWN** + `action={type:NONE,target:null}`, confidence = best score ที่ไม่ผ่านเกณฑ์ของ phrase นั้นๆ (กรณี gated phrase คะแนนอาจเกิน base threshold ได้แต่ไม่ผ่าน threshold+10)

กติกาเสริม:

- **Single-token gating** — คำโดดพยางค์เดียว/คำกว้าง ห้ามเป็น exact phrase ต้องผ่าน threshold สูงกว่า (threshold+10) — กัน false positive ที่ทำลาย never-guess-press
- **Ambiguity by design** — phrase กำกวมทางการแพทย์ เช่น "วัดความดันเด็ก" (Teen หรือ Infant?) **ห้าม**ใส่ใน registry — ต้องตกเป็น UNKNOWN ให้แอพถามผู้ใช้ระบุ (ดู [ADR-0004](0004-target-app-patient-monitor.md))
- **Extendable-stem guard** (เพิ่ม 2026-07-17 หลังพบจากการทดสอบเสียงจริง) — phrase ที่เป็น prefix ของ phrase ยาวกว่าใน intent อื่น (เช่น "วัดความดัน" → "วัดความดันเด็กโต"/"วัดความดันทารก") เรียกว่า *extendable stem*: ตำแหน่งถัดจากมันคือที่อยู่ของ qualifier (ประเภทผู้ป่วย) ถ้า input มีคำต่อท้าย stem ที่ระบบไม่รู้จัก อาจเป็น qualifier ที่ STT ถอดเพี้ยน (เจอจริง: whisper ถอด "วัดความดันเด็ก" เป็น "วัดความดันดิก" แล้ว matcher เดิม match "วัดความดัน" → Adult confidence 1.0 — guess-press เต็มๆ) → ต้องตอบ UNKNOWN; extendability ถ่ายทอดไปยัง phrase ที่**ลงท้าย**ด้วย stem ด้วย ("เริ่มวัดความดัน") และในชั้น fuzzy phrase กลุ่มนี้ใช้ whole-input ratio ที่ threshold+10 (ห้ามใช้ partial_ratio) — bare "วัดความดัน" เดี่ยวๆ (ไม่มี residue) ยังคง = Adult ตามเดิม
- **Hot-reload ต้องทน registry พัง** — reload wrap ใน try/except (yaml.YAMLError/KeyError/อื่นๆ) → log warning + ใช้ registry ตัวเก่าต่อ + จำ mtime ที่พังไว้เพื่อไม่ parse ซ้ำทุก request
- **Hot-reload** — registry = intents.yaml bind-mounted, เช็ค mtime ต่อ request (ถูกกว่า watchdog) — แก้ synonym สดๆ ในเดโม่ได้
- **Upgrade path** — embedding similarity แล้วค่อย LLM NLU เป็น implementation ใหม่ของ interface เดิม; contract/confidence/UNKNOWN semantics คงที่ (ดู architecture.md ข้อ 7)

ที่ไม่เลือกตอนนี้:

- **LLM/embedding ก่อน** — 9 intents phrase space ยังเล็กพอ rule-based deterministic กว่า, test เป็นตารางได้, latency ~ms, ไม่เพิ่ม dependency หนัก; LLM เพิ่ม non-determinism ตรงจุดที่ห้ามเดามั่วพอดี
- **On-device SpeechRecognizer fallback** — (1) mic contention กับ AudioRecord ของ push-to-talk (2) th-TH มักวิ่ง cloud — ขัด story "backend Docker คือของจริงที่เดโม่" (3) เพิ่ม code path ที่ต้อง test สองเท่า

## Consequences
- (+) Deterministic + อธิบายได้: ทุก match ชี้กลับไปที่ phrase/score ใน registry; unit test เป็นตาราง utterance→intent ครอบ normalize/particle/fuzzy/UNKNOWN/gating
- (+) Latency intent ~ms — budget เกือบทั้งหมดเหลือให้ STT
- (+) `/v1/command/text` ทำให้ QA จูน threshold/phrases ได้โดยไม่ต้องมีเสียง
- (−) Recall จำกัดที่ synonym ที่เขียนไว้ — paraphrase แปลกๆ จะตกเป็น UNKNOWN (ยอมรับโดยเจตนา: UNKNOWN ปลอดภัยกว่ากดผิด)
- (−) Registry โตแล้ว maintain synonym มือไม่ไหว → จุดสลับไป embedding ตาม upgrade path
- (−) fuzzy_threshold 82 เป็นค่าตั้งต้น — ต้องจูนกับ corpus วลีการแพทย์จริง 50 utterances ใน Sprint 2 (`make eval` ≥85%)
