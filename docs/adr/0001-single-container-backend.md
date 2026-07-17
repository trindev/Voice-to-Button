# ADR-0001: Single-container backend (voice-api) แทน 3-container

## Status
Accepted — 2026-07-17

## Context
Backend ต้องรันใน Docker บน OrbStack (Apple Silicon, CPU-only) และเป็นส่วนหนึ่งของเดโม่ มีสองทางเลือกหลัก:

1. **Single container** — service เดียว `voice-api` (FastAPI) รวม STT + intent เป็น internal modules
2. **3-container** — แยก gateway / stt-service / intent-service คุยกันผ่าน HTTP ภายใน compose network

Judge panel ประเมินทางเลือก (คะแนนเต็ม 10): single-container ได้ **feasibility 8.5, technical-risk 8** ชนะทางเลือก multi-container ทั้งสองแกน — เหตุหลักคือ timeline 4 สัปดาห์, ทีมเล็ก, และ failure surface วันเดโม่

## Decision
ใช้ **ONE Docker service: `voice-api`** (Python 3.11, FastAPI + Uvicorn, port 8000) โดยบังคับ internal seams ที่สะอาด:

- `app/stt/` — interface `SttEngine.transcribe(wav_bytes) -> TranscriptResult`
- `app/intent/` — interface `IntentMatcher.match(text) -> MatchResult`

ทั้งสอง interface รับ/คืนค่าที่ serialize ได้ (bytes/text/dataclass) ไม่ผูก framework — คือเส้นแบ่ง service ในอนาคต ("grafted" architecture: โครง multi-service ฝังไว้ใน module boundary)

## Consequences
- (+) Deploy/debug/healthcheck จุดเดียว; `docker compose ps` โชว์ 1 service healthy บนเวที; ไม่มี inter-service network เป็น failure mode เพิ่มวันเดโม่
- (+) ไม่มี serialization/HTTP overhead ระหว่าง STT→intent; latency budget ทั้งหมดเหลือให้ STT
- (+) แตกเป็น multi-service ภายหลังได้โดยไม่ rewrite — แทน implementation ด้วย remote client ที่ signature เดิม (StubEngine พิสูจน์ swap ผ่าน env var แล้วตั้งแต่ Sprint 1)
- (−) Scale STT แยกจาก API ไม่ได้ — ยอมรับได้: ผู้ใช้ 1 คน 1 เครื่องในเดโม่
- (−) Model load ทำให้ container start ช้า → แก้ด้วย `warm` flag ใน healthz + `start_period 120s`
- (−) วินัย seam อยู่ที่ code review ไม่ใช่ network boundary — QA ต้องเฝ้าไม่ให้ route logic รั่วเข้า module
