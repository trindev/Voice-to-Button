"""Unit tests for the whisper anti-hallucination segment gate.

filter_segments() is duck-typed, so these tests run without faster_whisper
(stub-mode container included).
"""
from collections import namedtuple

from app.stt.whisper_engine import filter_segments

Seg = namedtuple("Seg", ["text", "no_speech_prob", "avg_logprob"])


def test_clean_speech_passes_through() -> None:
    segments = [Seg(" วัดความดันผู้ใหญ่", 0.05, -0.2)]
    assert filter_segments(segments) == "วัดความดันผู้ใหญ่"


def test_hallucinated_segment_on_probable_silence_is_dropped() -> None:
    # The live failure mode: garbage audio hallucinated into command words
    # from INITIAL_PROMPT with high no_speech_prob and low avg_logprob.
    segments = [Seg(" โอทูเอส ปิดเครื่อง", 0.93, -1.4)]
    assert filter_segments(segments) == ""


def test_high_no_speech_but_confident_logprob_is_kept() -> None:
    # Both conditions must hold before dropping (classic Whisper heuristic):
    # a confidently decoded segment survives even if no_speech_prob is high.
    segments = [Seg(" ปิดเครื่อง", 0.8, -0.3)]
    assert filter_segments(segments) == "ปิดเครื่อง"


def test_consecutive_duplicate_segments_collapse() -> None:
    # Hallucination-loop signature seen live: "วัดความดันทารุ วัดความดันทารุ".
    segments = [
        Seg(" วัดความดันทารุ", 0.2, -0.5),
        Seg(" วัดความดันทารุ", 0.2, -0.5),
    ]
    assert filter_segments(segments) == "วัดความดันทารุ"


def test_non_adjacent_repeats_are_kept() -> None:
    segments = [
        Seg(" เปิดอีเคจี", 0.1, -0.3),
        Seg(" ปิดเครื่อง", 0.1, -0.3),
        Seg(" เปิดอีเคจี", 0.1, -0.3),
    ]
    assert filter_segments(segments) == "เปิดอีเคจี ปิดเครื่อง เปิดอีเคจี"


def test_mixed_good_and_bad_segments() -> None:
    segments = [
        Seg(" วัดความดันผู้ใหญ่", 0.1, -0.3),
        Seg(" โอทูเอส", 0.9, -1.8),
    ]
    assert filter_segments(segments) == "วัดความดันผู้ใหญ่"


def test_empty_and_whitespace_segments_ignored() -> None:
    segments = [Seg("  ", 0.1, -0.3), Seg("", 0.1, -0.3)]
    assert filter_segments(segments) == ""
