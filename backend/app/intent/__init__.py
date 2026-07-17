"""Intent matching: registry-driven, rule-based (see matcher.py)."""
from __future__ import annotations

from .matcher import IntentMatcher, MatchResult, UNKNOWN_ACTION, UNKNOWN_INTENT

__all__ = ["IntentMatcher", "MatchResult", "UNKNOWN_ACTION", "UNKNOWN_INTENT"]
