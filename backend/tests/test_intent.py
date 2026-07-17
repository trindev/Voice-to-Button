"""Table-driven tests for the Thai Patient Monitor intent matcher.

Covers: every intent, polite particles, Latin-mixed input, longest-match-wins,
ambiguity ("วัดความดันเด็ก" -> UNKNOWN), fuzzy near-misses, confirm flag,
UNKNOWN, and hot-reload (including a broken registry).
"""
from __future__ import annotations

import os
import pathlib
import textwrap

import pytest

import app.intent.matcher as matcher_module
from app.intent.matcher import IntentMatcher, UNKNOWN_INTENT

INTENTS_PATH = pathlib.Path(__file__).resolve().parents[1] / "intents.yaml"


@pytest.fixture(scope="module")
def matcher() -> IntentMatcher:
    return IntentMatcher(INTENTS_PATH)


def bump_mtime(path: pathlib.Path) -> None:
    """Force an mtime change even on coarse-grained filesystems."""
    stat = os.stat(path)
    os.utime(path, ns=(stat.st_atime_ns, stat.st_mtime_ns + 1_000_000_000))


# (utterance, expected_intent)
CASES = [
    # --- every intent, exact phrases ----------------------------------------
    ("วัดความดันผู้ใหญ่", "START_BP_ADULT"),
    ("เริ่มวัดความดันผู้ใหญ่", "START_BP_ADULT"),
    ("สตาร์ทบีพี", "START_BP_ADULT"),
    ("วัดความดันโหมดผู้ใหญ่", "START_BP_ADULT"),
    ("วัดความดันผู้ใหญ่ตัวใหญ่", "START_BP_ADULT_FAT"),
    ("วัดความดันคนอ้วน", "START_BP_ADULT_FAT"),
    ("บีพีผู้ใหญ่ตัวใหญ่", "START_BP_ADULT_FAT"),
    ("วัดความดันวัยรุ่น", "START_BP_TEEN"),
    ("บีพีเด็กโต", "START_BP_TEEN"),
    ("วัดความดันทารก", "START_BP_INFANT"),
    ("วัดความดันเด็กเล็ก", "START_BP_INFANT"),
    ("ขนาดคัฟ", "PRESS_CUFF_SIZE"),
    ("เปลี่ยนขนาดผ้าพันแขน", "PRESS_CUFF_SIZE"),
    ("เปิดอาร์อาร์", "TOGGLE_RR"),
    ("ปิดวัดการหายใจ", "TOGGLE_RR"),
    ("เปิดอีเคจี", "TOGGLE_EKG"),
    ("ปิดคลื่นไฟฟ้าหัวใจ", "TOGGLE_EKG"),
    ("เปิดโอทูเอส", "TOGGLE_O2S"),
    ("ปิดออกซิเจน", "TOGGLE_O2S"),
    ("ปิดเครื่อง", "POWER_OFF"),
    ("ปิดมอนิเตอร์", "POWER_OFF"),
    ("เพาเวอร์ออฟ", "POWER_OFF"),
    # --- gated single-token synonyms: whole-input only ------------------------
    ("ออฟ", "POWER_OFF"),
    ("off", "POWER_OFF"),
    ("Off ครับ", "POWER_OFF"),
    # --- bare "วัดความดัน" deliberately maps to Adult (device default mode) --
    ("วัดความดัน", "START_BP_ADULT"),
    ("เริ่มวัดความดัน", "START_BP_ADULT"),
    # --- "บีพีผู้ใหญ่" ends exactly on an ADULT phrase; the FAT superstring
    # --- phrase "บีพีผู้ใหญ่ตัวใหญ่" must not hijack it ----------------------
    ("บีพีผู้ใหญ่", "START_BP_ADULT"),
    # --- polite particles (stripped before matching) ------------------------
    ("ช่วยวัดความดันผู้ใหญ่หน่อยครับ", "START_BP_ADULT"),
    ("ช่วยวัดความดันทารกหน่อยค่ะ", "START_BP_INFANT"),
    ("ช่วยเปิดอีเคจีหน่อยครับ", "TOGGLE_EKG"),
    ("ปิดเครื่องด้วยนะคะ", "POWER_OFF"),
    ("เปลี่ยนขนาดคัฟทีครับ", "PRESS_CUFF_SIZE"),
    # --- Latin-mixed transcripts (phrases normalized with the same pipeline) -
    ("เปิด EKG", "TOGGLE_EKG"),
    ("ปิด rr หน่อย", "TOGGLE_RR"),
    ("เปิด O2S", "TOGGLE_O2S"),
    # --- normalization robustness -------------------------------------------
    ("วัด ความ ดัน ผู้ใหญ่", "START_BP_ADULT"),  # stray spaces
    # --- longest-match-wins: the more specific phrase must beat the
    # --- contained "วัดความดัน" substring ------------------------------------
    ("วัดความดันทารก", "START_BP_INFANT"),
    ("ช่วยวัดความดันเด็กทารกหน่อย", "START_BP_INFANT"),
    ("วัดความดันเด็กโต", "START_BP_TEEN"),
    ("ช่วยวัดความดันผู้ใหญ่ตัวใหญ่หน่อยครับ", "START_BP_ADULT_FAT"),
    # --- ambiguity: never guess between Teen and Infant ----------------------
    ("วัดความดันเด็ก", UNKNOWN_INTENT),
    ("ช่วยวัดความดันเด็กหน่อยครับ", UNKNOWN_INTENT),
    # --- STT-garbled qualifier after an extendable stem (found live: whisper
    # --- misheard "วัดความดันเด็ก" as "วัดความดันดิก"; collapsing into bare
    # --- "วัดความดัน" = Adult would be a guess-press) ------------------------
    ("วัดความดันดิก", UNKNOWN_INTENT),
    ("วัดความดันหูใหญ่", UNKNOWN_INTENT),
    ("เริ่มวัดความดันเด็ก", UNKNOWN_INTENT),
    ("เริ่มวัดความดันดิก", UNKNOWN_INTENT),
    # --- but residue after a NON-extendable phrase stays tolerant ------------
    ("เปิดอีเคจีตอนนี้", "TOGGLE_EKG"),
    # --- UNKNOWN (never guess-press) -----------------------------------------
    ("สวัสดีครับ", UNKNOWN_INTENT),
    ("วันนี้อากาศดีมาก", UNKNOWN_INTENT),
    ("ขอข้าวผัดหนึ่งจาน", UNKNOWN_INTENT),
    ("วัด", UNKNOWN_INTENT),  # short fragment must not partial-match a phrase
    ("ปิด", UNKNOWN_INTENT),  # broad word: too ambiguous (ปิดอะไร?) — gated out
    ("เปิดออฟฟิศ", UNKNOWN_INTENT),  # gated "ออฟ" must not hijack a longer utterance
    ("", UNKNOWN_INTENT),
    ("ครับ", UNKNOWN_INTENT),  # particles only -> empty after stripping
]


@pytest.mark.parametrize("utterance,expected", CASES)
def test_intent_table(matcher: IntentMatcher, utterance: str, expected: str) -> None:
    result = matcher.match(utterance)
    assert result.intent == expected, (
        f"{utterance!r}: expected {expected}, got {result.intent} "
        f"(matched_by={result.matched_by}, phrase={result.matched_phrase}, "
        f"confidence={result.confidence})"
    )


# --- fuzzy near-misses (must match, but via the fuzzy path) -----------------

FUZZY_CASES = [
    ("วัดความดังผู้ใหญ่", "START_BP_ADULT"),  # ดัง instead of ดัน (ASR slip)
    ("เปิดอีเคจ", "TOGGLE_EKG"),  # truncated last vowel
]


@pytest.mark.parametrize("utterance,expected", FUZZY_CASES)
def test_fuzzy_near_miss(matcher: IntentMatcher, utterance: str, expected: str) -> None:
    result = matcher.match(utterance)
    assert result.intent == expected
    assert result.matched_by == "fuzzy"
    assert 0.0 < result.confidence < 1.0


# --- contract details --------------------------------------------------------


def test_exact_match_confidence_and_action(matcher: IntentMatcher) -> None:
    result = matcher.match("วัดความดันผู้ใหญ่")
    assert result.matched_by == "exact"
    assert result.confidence == 1.0
    assert result.action == {
        "type": "PRESS",
        "target": "start_bp_adult",
        "confirm": False,
    }


def test_power_off_requires_confirm(matcher: IntentMatcher) -> None:
    result = matcher.match("ปิดเครื่อง")
    assert result.intent == "POWER_OFF"
    assert result.action == {
        "type": "PRESS",
        "target": "power_off",
        "confirm": True,
    }


def test_confirm_defaults_to_false_everywhere(matcher: IntentMatcher) -> None:
    for utterance in ("วัดความดันทารก", "เปิดอาร์อาร์", "ขนาดคัฟ"):
        result = matcher.match(utterance)
        assert result.action["confirm"] is False, utterance


def test_action_types_are_contract_enum(matcher: IntentMatcher) -> None:
    for utterance, expected_type in (
        ("วัดความดันผู้ใหญ่", "PRESS"),
        ("เปิดอีเคจี", "TOGGLE"),
        ("ประโยคที่ไม่เกี่ยวเลย", "NONE"),
    ):
        assert matcher.match(utterance).action["type"] == expected_type


def test_unknown_action_shape(matcher: IntentMatcher) -> None:
    result = matcher.match("ทดสอบประโยคที่ไม่เกี่ยวข้องเลย")
    assert result.intent == UNKNOWN_INTENT
    assert result.action == {"type": "NONE", "target": None, "confirm": False}
    assert 0.0 <= result.confidence < 1.0  # best score below its threshold


def test_garbled_qualifier_never_falls_through_to_fuzzy(
    matcher: IntentMatcher,
) -> None:
    # "วัดความดันดิก" scores 100 on partial_ratio against the extendable stem
    # "วัดความดัน"; extendable phrases must use whole-input ratio at
    # threshold + 10 so a garbled qualifier cannot sneak in via fuzzy either.
    result = matcher.match("วักความดันดิก")  # stem itself garbled too
    assert result.intent == UNKNOWN_INTENT
    assert result.matched_by is None


def test_ambiguous_input_never_falls_through_to_fuzzy(
    matcher: IntentMatcher,
) -> None:
    # "วัดความดันเด็ก" fuzzy-scores above threshold against the TEEN phrase;
    # the exact-stage ambiguity verdict must win (never-guess-press).
    result = matcher.match("วัดความดันเด็ก")
    assert result.intent == UNKNOWN_INTENT
    assert result.matched_by is None
    assert result.action == {"type": "NONE", "target": None, "confirm": False}


# --- exact-stage tie -> UNKNOWN ----------------------------------------------


def test_equal_length_tie_across_intents_is_unknown(tmp_path: pathlib.Path) -> None:
    registry = tmp_path / "intents.yaml"
    registry.write_text(
        textwrap.dedent(
            """
            version: 2
            fuzzy_threshold: 82
            intents:
              - id: MODE_DAY
                action: {type: PRESS, target: day}
                phrases: [โหมดกลางวัน]
              - id: MODE_NIGHT
                action: {type: PRESS, target: night}
                phrases: [โหมดกลางคืน]
            """
        ),
        encoding="utf-8",
    )
    matcher = IntentMatcher(registry)
    # Both equally long phrases are contained -> ambiguous -> UNKNOWN.
    assert matcher.match("โหมดกลางวันโหมดกลางคืน").intent == UNKNOWN_INTENT
    # Sanity: each alone still resolves.
    assert matcher.match("โหมดกลางวัน").intent == "MODE_DAY"


# --- registry validation -------------------------------------------------------


def test_invalid_action_type_rejected_at_load(tmp_path: pathlib.Path) -> None:
    registry = tmp_path / "intents.yaml"
    registry.write_text(
        textwrap.dedent(
            """
            version: 2
            intents:
              - id: BAD
                action: {type: NAVIGATE, target: back}
                phrases: [ย้อนกลับ]
            """
        ),
        encoding="utf-8",
    )
    with pytest.raises(ValueError):
        IntentMatcher(registry)


# --- hot reload ---------------------------------------------------------------

GOOD_V1 = """
version: 2
fuzzy_threshold: 82
intents:
  - id: TEST_A
    action: {type: PRESS, target: a}
    phrases: [ทดสอบระบบ]
"""

GOOD_V2 = """
version: 2
fuzzy_threshold: 82
intents:
  - id: TEST_B
    action: {type: PRESS, target: b}
    phrases: [คำสั่งพิเศษ]
"""


def test_hot_reload_via_mtime(tmp_path: pathlib.Path) -> None:
    registry = tmp_path / "intents.yaml"
    registry.write_text(GOOD_V1, encoding="utf-8")
    matcher = IntentMatcher(registry)
    assert matcher.match("ทดสอบระบบ").intent == "TEST_A"
    assert matcher.match("คำสั่งพิเศษ").intent == UNKNOWN_INTENT

    registry.write_text(GOOD_V2, encoding="utf-8")
    bump_mtime(registry)
    assert matcher.match("คำสั่งพิเศษ").intent == "TEST_B"
    assert matcher.match("ทดสอบระบบ").intent == UNKNOWN_INTENT


def test_hot_reload_survives_broken_yaml(
    tmp_path: pathlib.Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    registry = tmp_path / "intents.yaml"
    registry.write_text(GOOD_V1, encoding="utf-8")
    matcher = IntentMatcher(registry)
    assert matcher.match("ทดสอบระบบ").intent == "TEST_A"

    # Count parse attempts to prove the broken file is not re-parsed per call.
    calls = {"n": 0}
    real_safe_load = matcher_module.yaml.safe_load

    def counting_safe_load(stream):
        calls["n"] += 1
        return real_safe_load(stream)

    monkeypatch.setattr(matcher_module.yaml, "safe_load", counting_safe_load)

    registry.write_text("intents: [ {id: BROKEN, phrases: [", encoding="utf-8")
    bump_mtime(registry)
    # Broken file -> warning + keep serving the last good registry.
    assert matcher.match("ทดสอบระบบ").intent == "TEST_A"
    assert calls["n"] == 1
    # Same broken mtime -> not parsed again on the next request.
    assert matcher.match("ทดสอบระบบ").intent == "TEST_A"
    assert calls["n"] == 1

    # A fixed file (new mtime) reloads normally.
    registry.write_text(GOOD_V2, encoding="utf-8")
    bump_mtime(registry)
    assert matcher.match("คำสั่งพิเศษ").intent == "TEST_B"
    assert calls["n"] == 2


def test_hot_reload_survives_semantically_broken_registry(
    tmp_path: pathlib.Path,
) -> None:
    registry = tmp_path / "intents.yaml"
    registry.write_text(GOOD_V1, encoding="utf-8")
    matcher = IntentMatcher(registry)
    assert matcher.match("ทดสอบระบบ").intent == "TEST_A"

    # Valid YAML but invalid action type -> rejected, old registry kept.
    registry.write_text(
        textwrap.dedent(
            """
            version: 2
            intents:
              - id: BAD
                action: {type: LAUNCH_ROCKET, target: x}
                phrases: [ทดสอบระบบ]
            """
        ),
        encoding="utf-8",
    )
    bump_mtime(registry)
    result = matcher.match("ทดสอบระบบ")
    assert result.intent == "TEST_A"
    assert result.action == {"type": "PRESS", "target": "a", "confirm": False}
