"""Rule-based Thai intent matcher for the Patient Monitor command set.

Pipeline: normalize -> strip polite particles -> newmm tokenize -> drop
spaces -> lowercase -> exact stage (longest-match-wins) -> RapidFuzz fuzzy
fallback -> UNKNOWN.

Core principle "never guess-press":
- Exact stage is longest-match-wins ACROSS all intents ("วัดความดัน" is a
  substring of "วัดความดันทารก"; the longer, more specific phrase must win).
- If the longest contained phrases tie in length but belong to different
  intents, the input is ambiguous -> UNKNOWN.
- A phrase that is a strict prefix of a longer phrase of a DIFFERENT intent
  (e.g. "วัดความดัน" extends toward "วัดความดันเด็กโต" TEEN / "วัดความดันทารก"
  INFANT) is *extendable*: the position right after it is where a qualifier
  such as the patient category lives. If the input continues past an
  extendable phrase with ANY unrecognized residue, that residue may be an
  STT-garbled qualifier ("วัดความดันเด็ก" misheard as "วัดความดันดิก") ->
  UNKNOWN, the app must ask. Only an input that ends exactly on the phrase
  is trusted (bare "วัดความดัน" deliberately means START_BP_ADULT, the device
  default mode; see ADR-0004). Extendability is inherited by phrases that END
  with an extendable stem ("เริ่มวัดความดัน" ends with "วัดความดัน", so
  "เริ่มวัดความดันเด็ก" is UNKNOWN too). In the fuzzy stage extendable
  phrases are compared with whole-input fuzz.ratio (never partial_ratio) at
  threshold + 10, like gated phrases, for the same reason.
- If nothing scores above the fuzzy threshold, return UNKNOWN.
- Short single-token phrases are *gated*: they never exact-match and only
  match via whole-input fuzz.ratio at threshold + 10.
- Fuzzy is a hybrid: fuzz.partial_ratio when the input is longer than the
  phrase, fuzz.ratio when the input is shorter than or equal to the phrase
  (partial_ratio would let a 2-char input "hit" inside any long phrase).
- UNKNOWN confidence = the best score that did not pass its phrase's own
  required threshold (it can exceed the base threshold for gated phrases).

Phrases are normalized at load time with the same pipeline as the input, so
Latin-mixed transcripts such as "เปิด EKG" match the phrase "เปิดekg".

The registry (intents.yaml) is hot-reloaded with a cheap mtime check per
call. A broken registry (bad YAML, missing keys, invalid action type) is
logged and the last good registry keeps serving; the failing mtime is
remembered so the broken file is not re-parsed on every request.
"""
from __future__ import annotations

import logging
import os
from dataclasses import dataclass
from typing import Optional

import yaml
from pythainlp import word_tokenize
from pythainlp.util import normalize
from rapidfuzz import fuzz

logger = logging.getLogger(__name__)

UNKNOWN_INTENT = "UNKNOWN"
UNKNOWN_ACTION = {"type": "NONE", "target": None, "confirm": False}

ALLOWED_ACTION_TYPES = {"PRESS", "TOGGLE", "NONE"}

# Polite particles stripped from input (per decision record).
PARTICLES = {"ครับ", "ค่ะ", "คะ", "นะ", "หน่อย", "ด้วย", "ที"}

DEFAULT_FUZZY_THRESHOLD = 82
# Gated phrases must beat fuzzy_threshold + bonus (capped at 100).
GATED_THRESHOLD_BONUS = 10
# A phrase is gated when it is a single newmm token AND this short or shorter.
MAX_GATED_PHRASE_CHARS = 3


@dataclass(frozen=True)
class MatchResult:
    intent: str
    action: dict
    confidence: float
    matched_by: Optional[str] = None  # "exact" | "fuzzy" | None (UNKNOWN)
    matched_phrase: Optional[str] = None


@dataclass(frozen=True)
class _Phrase:
    text: str  # normalized phrase
    gated: bool
    # True when a longer phrase of a DIFFERENT intent starts with this
    # phrase — the position after it is where a qualifier (e.g. patient
    # category) belongs, so trailing residue must never be guessed over.
    extendable: bool = False


@dataclass(frozen=True)
class _Intent:
    id: str
    action: dict
    phrases: tuple


class IntentMatcher:
    def __init__(self, intents_path) -> None:
        self._path = str(intents_path)
        self._mtime_ns: int = -1
        self._threshold: int = DEFAULT_FUZZY_THRESHOLD
        self._intents: tuple = ()
        # The first load is strict: a broken registry at startup must fail
        # fast instead of silently serving an empty command set.
        self._reload(os.stat(self._path).st_mtime_ns)

    # ------------------------------------------------------------------ load

    def _maybe_reload(self) -> None:
        """Hot-reload the registry when the file mtime changed.

        Reload failures never take the service down: the last good registry
        keeps serving and the failing mtime is remembered so a broken file is
        parsed once, not on every request.
        """
        try:
            mtime_ns = os.stat(self._path).st_mtime_ns
        except OSError:
            return  # keep serving the last good registry
        if mtime_ns == self._mtime_ns:
            return
        try:
            self._reload(mtime_ns)
        except Exception as exc:  # yaml.YAMLError, KeyError, ValueError, ...
            self._mtime_ns = mtime_ns  # do not re-parse the broken file
            logger.warning(
                "intents registry reload failed (%s: %s); keeping the last "
                "good registry (%d intents)",
                type(exc).__name__,
                exc,
                len(self._intents),
            )

    def _reload(self, mtime_ns: int) -> None:
        """Parse and validate the registry, then commit it atomically."""
        with open(self._path, "r", encoding="utf-8") as fh:
            data = yaml.safe_load(fh) or {}
        threshold = int(data.get("fuzzy_threshold", DEFAULT_FUZZY_THRESHOLD))
        intents = []
        for item in data.get("intents", []):
            phrases = []
            for raw in item.get("phrases", []):
                # Same pipeline as the input, so Latin-mixed transcripts
                # ("เปิด EKG") match Latin-mixed phrases ("เปิดekg").
                text = self._normalize_input(str(raw))
                if not text:
                    continue
                phrases.append(_Phrase(text=text, gated=self._is_gated(text)))
            # Longest phrases first so matched_phrase is the most specific one.
            phrases.sort(key=lambda p: len(p.text), reverse=True)
            intents.append(
                _Intent(
                    id=str(item["id"]),
                    action=self._normalize_action(item.get("action")),
                    phrases=tuple(phrases),
                )
            )
        # Mark extendable phrases (needs the cross-intent view, so this runs
        # after the whole file is parsed): a phrase that is a strict prefix
        # of a longer phrase of a different intent must never exact-match
        # with trailing residue nor fuzzy-match via partial_ratio.
        intents = self._mark_extendable(intents)
        # Commit only after the whole file parsed and validated.
        self._threshold = threshold
        self._intents = tuple(intents)
        self._mtime_ns = mtime_ns

    @staticmethod
    def _mark_extendable(intents: list) -> list:
        all_phrases = [
            (intent.id, phrase.text) for intent in intents for phrase in intent.phrases
        ]

        def _is_stem(intent_id: str, text: str) -> bool:
            # A strict prefix of a longer phrase of a DIFFERENT intent: the
            # position right after it is where a qualifier belongs.
            return any(
                other_id != intent_id
                and len(other_text) > len(text)
                and other_text.startswith(text)
                for other_id, other_text in all_phrases
            )

        stems = {text for intent_id, text in all_phrases if _is_stem(intent_id, text)}

        marked = []
        for intent in intents:
            phrases = []
            for phrase in intent.phrases:
                # Direct stem, or ends with one ("เริ่มวัดความดัน" ends with
                # the stem "วัดความดัน" and leaves the same qualifier slot
                # open at its tail).
                extendable = phrase.text in stems or any(
                    phrase.text != stem and phrase.text.endswith(stem)
                    for stem in stems
                )
                phrases.append(
                    _Phrase(
                        text=phrase.text,
                        gated=phrase.gated,
                        extendable=extendable,
                    )
                )
            marked.append(
                _Intent(id=intent.id, action=intent.action, phrases=tuple(phrases))
            )
        return marked

    @staticmethod
    def _normalize_action(raw) -> dict:
        """Validate and normalize an action mapping from the registry.

        Contract: type is one of PRESS | TOGGLE | NONE; confirm is an
        optional bool defaulting to false and is ALWAYS present in the
        normalized action (the app relies on it for confirmation dialogs).
        """
        action = dict(raw or {})
        action_type = str(action.get("type", "NONE")).upper()
        if action_type not in ALLOWED_ACTION_TYPES:
            raise ValueError(
                f"invalid action type {action_type!r} "
                f"(allowed: {sorted(ALLOWED_ACTION_TYPES)})"
            )
        return {
            "type": action_type,
            "target": action.get("target"),
            "confirm": bool(action.get("confirm", False)),
        }

    @staticmethod
    def _is_gated(phrase: str) -> bool:
        """Single-token gating rule (never-guess-press).

        Short, single-token phrases are too ambiguous to exact-match; they
        may only win via whole-input fuzzy comparison at a higher threshold.
        """
        tokens = [t for t in word_tokenize(phrase, engine="newmm") if t.strip()]
        return len(tokens) == 1 and len(phrase) <= MAX_GATED_PHRASE_CHARS

    # ------------------------------------------------------------- normalize

    @staticmethod
    def _normalize_input(text: str) -> str:
        """normalize -> tokenize (newmm) -> drop particles/spaces -> lowercase."""
        text = normalize((text or "").strip())
        if not text:
            return ""
        tokens = word_tokenize(text, engine="newmm")
        kept = [t for t in tokens if t.strip() and t not in PARTICLES]
        return "".join(kept).lower()

    # ----------------------------------------------------------------- match

    def match(self, text: str) -> MatchResult:
        self._maybe_reload()
        norm = self._normalize_input(text)
        if not norm:
            return MatchResult(UNKNOWN_INTENT, dict(UNKNOWN_ACTION), 0.0)

        # Pass 1: exact stage (gated phrases excluded).
        exact = self._match_exact(norm)
        if exact is not None:
            return exact

        # Pass 2: fuzzy fallback.
        return self._match_fuzzy(norm)

    def _match_exact(self, norm: str) -> Optional[MatchResult]:
        """Exact phrase containment, longest-match-wins across all intents.

        Returns None when no phrase is contained (fall through to fuzzy),
        an exact MatchResult on an unambiguous hit, or UNKNOWN when the
        input is ambiguous (never-guess-press) — ambiguity must NOT fall
        through to fuzzy, which would guess.
        """
        best_len = 0
        hits: list[tuple[_Intent, _Phrase, int]] = []
        for intent in self._intents:
            for phrase in intent.phrases:
                if phrase.gated:
                    continue
                pos = norm.find(phrase.text)
                if pos < 0:
                    continue
                if len(phrase.text) > best_len:
                    best_len = len(phrase.text)
                    hits = [(intent, phrase, pos)]
                elif len(phrase.text) == best_len:
                    hits.append((intent, phrase, pos))
        if not hits:
            return None

        # Ambiguous tie: equally long winning phrases from different intents.
        if len({intent.id for intent, _, _ in hits}) > 1:
            return MatchResult(UNKNOWN_INTENT, dict(UNKNOWN_ACTION), 0.0)

        intent, phrase, pos = hits[0]
        residue = norm[pos + len(phrase.text):]
        if residue and phrase.extendable:
            # Input continues past an extendable phrase: the residue sits
            # exactly where a qualifier (e.g. patient category) belongs and
            # may be an STT-garbled one — "วัดความดันเด็ก" (ambiguous by
            # design) misheard as "วัดความดันดิก" must NOT collapse into
            # bare "วัดความดัน" = START_BP_ADULT. Pressing would be a guess
            # -> UNKNOWN, the app must ask. (When the residue is empty the
            # input ends exactly on the registered phrase and is trusted.)
            return MatchResult(UNKNOWN_INTENT, dict(UNKNOWN_ACTION), 0.0)
        return MatchResult(intent.id, dict(intent.action), 1.0, "exact", phrase.text)

    def _match_fuzzy(self, norm: str) -> MatchResult:
        """Hybrid fuzzy fallback (see module docstring)."""
        gated_threshold = min(100, self._threshold + GATED_THRESHOLD_BONUS)
        best_score = 0.0  # best score overall (reported for UNKNOWN)
        best_hit = None  # (score, intent, phrase) among those passing threshold
        for intent in self._intents:
            for phrase in intent.phrases:
                if phrase.gated or phrase.extendable or len(norm) <= len(phrase.text):
                    # Whole-input comparison: a short input must resemble the
                    # entire phrase, not merely appear inside it. Extendable
                    # phrases (see _mark_extendable) always compare whole —
                    # partial_ratio would let "วัดความดัน" hit inside a
                    # garbled "วักความดันดิก" and guess the patient category.
                    score = fuzz.ratio(phrase.text, norm)
                else:
                    score = fuzz.partial_ratio(phrase.text, norm)
                required = (
                    gated_threshold
                    if (phrase.gated or phrase.extendable)
                    else self._threshold
                )
                if score > best_score:
                    best_score = score
                if score >= required and (best_hit is None or score > best_hit[0]):
                    best_hit = (score, intent, phrase)

        if best_hit is not None:
            score, intent, phrase = best_hit
            return MatchResult(
                intent.id,
                dict(intent.action),
                round(score / 100.0, 4),
                "fuzzy",
                phrase.text,
            )
        # UNKNOWN: confidence = best score that did not pass its phrase's own
        # required threshold (may exceed the base threshold for gated phrases).
        return MatchResult(
            UNKNOWN_INTENT, dict(UNKNOWN_ACTION), round(best_score / 100.0, 4)
        )
