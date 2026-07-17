---
name: add-command
description: เพิ่มคำสั่งเสียงใหม่ end-to-end — เพิ่ม intent ใน intents.yaml (ตามกติกา single-token gating), เพิ่ม test, ประสาน fe ถ้ามีปุ่มใหม่, รัน test+smoke และอัพเดต api-contract
---

# Add Command — เพิ่มคำสั่งเสียงใหม่ end-to-end

ใช้เมื่อต้องการเพิ่ม intent/คำสั่งเสียงใหม่ หรือเพิ่ม synonym ให้ intent เดิม

## ขั้นตอน

1. **เพิ่ม intent ใน `backend/intents.yaml`**
   - โครง: `id` (UPPER_SNAKE เช่น `SILENCE_ALARM`), `action: {type, target, confirm}`, `phrases: [...]` — ตัวอย่าง: เพิ่มคำสั่ง "เงียบเสียงเตือน" → `SILENCE_ALARM` / `{type: PRESS, target: btn_silence_alarm, confirm: false}`
   - **กติกา single-token gating (สำคัญ — never-guess-press):** คำโดดพยางค์เดียวหรือคำความหมายกว้าง (เช่น "วัด", "ปิด", "เด็ก") **ห้าม**ใส่เป็น exact phrase — ปล่อยให้ fuzzy matcher (threshold 82) จัดการ เพื่อไม่ให้เดามั่วแล้วกดผิดปุ่ม
   - **กติกา medical ambiguity (ADR-0004):** phrase ที่กำกวมทางการแพทย์ เช่น "วัดความดันเด็ก" (Teen หรือ Infant?) **ห้าม**ใส่ใน intents.yaml — ต้องตกเป็น UNKNOWN ให้แอพถามผู้ใช้ระบุ; ปุ่มอันตราย (เช่น POWER_OFF) ต้องตั้ง `confirm: true`
   - phrases ควรครอบรูปพูดจริง: มี/ไม่มี "กด", มี particle (ครับ/ค่ะ/หน่อย) ไม่ต้องใส่เพราะ matcher strip ให้แล้ว

2. **เพิ่มเคสใน `backend/tests/test_intent.py`**
   - เพิ่มแถวในตาราง utterance→intent: เคสตรงตัว, เคสมี particle, เคส fuzzy near-miss, และเคสที่**ต้องได้ UNKNOWN** (คำกว้างที่ห้าม match)

3. **ถ้าเป็นปุ่ม/target ใหม่ฝั่งแอพ** — แจ้ง fe ให้:
   - เพิ่ม target ใน `CommandDispatcher` (map `{type,target}` → onClick)
   - เพิ่ม UI element ในหน้า demo screen
   - ถ้าเป็นแค่ synonym ของ target เดิม ข้ามขั้นนี้ได้ (hot-reload จาก intents.yaml พอ)

4. **รันตรวจ**
   ```bash
   make test
   make smoke
   ```
   ต้องเขียวทั้งคู่ก่อนเปิด PR

5. **อัพเดต `docs/api-contract.md` ส่วน intent list** — เพิ่ม intent ใหม่ (id, action, ตัวอย่าง phrase) การแก้ส่วนนี้ต้องแจ้ง sa

6. เปิด PR ตาม git workflow ปกติ (feature branch, Conventional Commits เช่น `feat(intent): add SILENCE_ALARM`, tech lead merge)

## เช็คก่อนจบ
- [ ] ไม่มี single-token/คำกว้างเป็น exact phrase
- [ ] ไม่มี phrase กำกวมทางการแพทย์ (เช่น "วัดความดันเด็ก") และปุ่มอันตรายตั้ง `confirm: true`
- [ ] มี test ทั้ง positive และ UNKNOWN case
- [ ] fe รับทราบแล้ว (ถ้ามีปุ่มใหม่)
- [ ] `make test` + `make smoke` ผ่าน
- [ ] intent list ใน api-contract.md อัพเดตแล้ว
