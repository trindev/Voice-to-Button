# Voice-to-Button MVP — developer entrypoints (see backend/README.md)
COMPOSE ?= docker compose
BASE_URL ?= http://localhost:8000

.PHONY: up up-stub down logs build test smoke bench eval demo

up: ## Start the backend (whisper engine by default)
	$(COMPOSE) up -d

up-stub: ## Start the backend with the stub STT engine (walking skeleton / CI)
	STT_ENGINE=stub $(COMPOSE) up -d

down: ## Stop and remove containers
	$(COMPOSE) down

logs: ## Tail backend logs
	$(COMPOSE) logs -f voice-api

build: ## Build the backend image
	$(COMPOSE) build

test: ## Run pytest inside the container (stub STT: fast, no model download)
	$(COMPOSE) run --rm --no-deps -e STT_ENGINE=stub voice-api python -m pytest -q

smoke: ## End-to-end smoke test against a running backend
	bash scripts/smoke.sh

bench: ## Measure per-fixture latency against a running backend
	@python3 scripts/make_fixture.py >/dev/null
	@echo "Benchmarking $(BASE_URL) with scripts/fixtures/*.wav"
	@for f in scripts/fixtures/*.wav; do \
		[ -e "$$f" ] || continue; \
		echo "-- $$f"; \
		curl -fsS -X POST "$(BASE_URL)/v1/command" -F "audio=@$$f;type=audio/wav" \
		| python3 -c 'import json,sys; d=json.load(sys.stdin); t=d["timings_ms"]; print("   intent=%s confidence=%s stt=%sms intent=%sms total=%sms" % (d["intent"], d["confidence"], t["stt"], t["intent"], t["total"]))'; \
	done
	@echo "NOTE: fixtures are synthetic tones for now; the recorded Thai speech corpus arrives in Sprint 2."

eval: ## Intent accuracy over the recorded corpus (harness lands in Sprint 2)
	@if ls scripts/corpus/*.wav >/dev/null 2>&1; then \
		echo "Corpus found in scripts/corpus/ — the accuracy harness lands in Sprint 2 (gate: intent accuracy >= 85%)."; \
	else \
		echo "No eval corpus yet (expected scripts/corpus/*.wav — testers record ~50 Thai utterances in Sprint 2)."; \
		echo "Gate: intent accuracy >= 85%. Meanwhile, exercising the intent engine via /v1/command/text:"; \
		for t in "วัดความดันผู้ใหญ่" "ช่วยวัดความดันทารกหน่อยครับ" "เปิดอีเคจี" "ปิดเครื่อง" "วัดความดันเด็ก" "ประโยคที่ไม่เกี่ยวข้อง"; do \
			printf "  %s -> " "$$t"; \
			printf '{"text":"%s"}' "$$t" \
			| curl -fsS -X POST "$(BASE_URL)/v1/command/text" -H 'Content-Type: application/json' -d @- \
			| python3 -c 'import json,sys; d=json.load(sys.stdin); print("%s (confidence %.2f)" % (d["intent"], d["confidence"]))'; \
		done; \
	fi

demo: ## Go/no-go check: up + wait for warm healthz + golden smoke
	$(MAKE) up
	bash scripts/smoke.sh
	@echo "GO: backend is warm and the smoke test passed."
