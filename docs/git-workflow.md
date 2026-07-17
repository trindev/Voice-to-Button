# Git Workflow — Voice-to-Button MVP

โปรเจคนี้ใช้ **trunk-based development แบบเรียบง่าย** เหมาะกับทีม agent ขนาดเล็กและ timeline 4 สัปดาห์

## Branch strategy

| Branch | บทบาท | กติกา |
|---|---|---|
| `main` | สาย demo — ต้อง build ผ่านและ demo ได้เสมอ | ห้าม commit ตรง ยกเว้น docs เล็กน้อย; เข้าได้ทาง merge จาก feature branch ที่ผ่าน review แล้วเท่านั้น |
| `feature/<area>-<desc>` | งานแต่ละชิ้น อายุสั้น (1–3 วัน) | `<area>` = `be` `fe` `qa` `docs` `infra` เช่น `feature/be-stt-service`, `feature/fe-mic-capture` |
| `fix/<desc>` | แก้บั๊ก | แตกจาก `main` แล้ว merge กลับเร็วที่สุด |

- **Squash merge** เข้า `main` เสมอ เพื่อให้ประวัติบน main อ่านง่าย 1 commit = 1 งานที่จบแล้ว
- ติด **tag** ปิดท้ายทุก sprint: `v0.1.0-s1`, `v0.2.0-s2`, … และ `v1.0.0-mvp` วัน demo

## Commit message — Conventional Commits

```
<type>(<scope>): <subject ภาษาอังกฤษ สั้น กระชับ>

[body อธิบายเหตุผล — จะเขียนไทยหรืออังกฤษก็ได้]
```

- `type`: `feat` `fix` `docs` `test` `refactor` `chore` `ci`
- `scope`: `stt` `intent` `api` `android` `compose` `docs` `agents`
- ตัวอย่าง: `feat(stt): add faster-whisper transcribe endpoint`

## Definition of Done ก่อน merge เข้า main

1. โค้ด build/run ผ่านใน Docker (`docker compose up` ไม่พัง, healthcheck เขียว)
2. มี test ครอบพฤติกรรมหลักของงานชิ้นนั้น และ test ทั้งหมดผ่าน
3. ผ่าน code review (ใช้ `/code-review` หรือให้ qa agent รีวิว diff)
4. อัพเดตเอกสารที่กระทบ (API contract, README ของ service)

## ขั้นตอนมาตรฐานของ agent ทุกตัว

Remote: `git@github.com:trindev/Voice-to-Button.git` (origin) — merge ผ่าน **Pull Request** เท่านั้น

```bash
git checkout main && git pull origin main
git checkout -b feature/be-stt-service
# ...ทำงาน + commit เป็นระยะ...
# ก่อน push: รัน make test + smoke ให้ผ่าน
git push -u origin feature/be-stt-service
gh pr create --fill                       # เปิด PR แล้วแจ้ง qa agent รีวิว — จบหน้าที่ของ agent ตรงนี้
```

**การ merge เป็นสิทธิ์ของ tech lead เท่านั้น** — agent ห้ามรัน `gh pr merge` เอง ทุก PR ต้องผ่าน review + Definition of Done แล้ว tech lead เป็นผู้ merge:

```bash
gh pr merge <number> --squash --delete-branch   # tech lead เท่านั้น
```

**แนะนำตั้ง branch protection บน `main`** (Settings → Branches): require PR before merging + require conversation resolution เพื่อกัน agent merge ข้ามขั้นตอน
