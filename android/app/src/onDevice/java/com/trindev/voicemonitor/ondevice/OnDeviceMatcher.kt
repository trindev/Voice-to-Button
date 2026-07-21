package com.trindev.voicemonitor.ondevice

/**
 * On-device port of the backend rule-based intent matcher
 * (backend/app/intent/matcher.py). Faithful to the same never-guess-press
 * rules: exact longest-match-wins across intents, tie -> UNKNOWN, the
 * extendable-stem guard (ADR-0003), and the hybrid fuzzy fallback with the
 * gated/extendable +10 threshold.
 *
 * Pure JVM (no android.*) so it is unit-testable headless. Phrase-level flags
 * (gated/extendable) and normalized phrase text come precompiled from the
 * real backend pipeline; see [CompiledRegistry].
 */
class OnDeviceMatcher(private val registry: CompiledRegistry) {

    data class MatchResult(
        val intent: String,
        val action: CompiledAction,
        val confidence: Double,
        val matchedBy: String?, // "exact" | "fuzzy" | null (UNKNOWN)
    )

    private val unknownAction = CompiledAction(type = "NONE", target = null, confirm = false)
    private fun unknown(confidence: Double = 0.0) =
        MatchResult(UNKNOWN, unknownAction, confidence, null)

    fun match(text: String): MatchResult {
        val norm = ThaiText.normalizeInput(text, registry.particles)
        if (norm.isEmpty()) return unknown()
        return matchExact(norm) ?: matchFuzzy(norm)
    }

    /**
     * Exact phrase containment, longest-match-wins across all intents.
     * Returns null when nothing is contained (fall through to fuzzy), an
     * exact result on an unambiguous hit, or UNKNOWN when the input is
     * ambiguous — which must NOT fall through to fuzzy (that would guess).
     */
    private fun matchExact(norm: String): MatchResult? {
        var bestLen = 0
        val hits = ArrayList<Triple<CompiledIntent, CompiledPhrase, Int>>()
        for (intent in registry.intents) {
            for (phrase in intent.phrases) {
                if (phrase.gated) continue
                val pos = norm.indexOf(phrase.text)
                if (pos < 0) continue
                when {
                    phrase.text.length > bestLen -> {
                        bestLen = phrase.text.length
                        hits.clear()
                        hits.add(Triple(intent, phrase, pos))
                    }
                    phrase.text.length == bestLen -> hits.add(Triple(intent, phrase, pos))
                }
            }
        }
        if (hits.isEmpty()) return null

        // Ambiguous tie: equally long winning phrases from different intents.
        if (hits.map { it.first.id }.distinct().size > 1) return unknown()

        val (intent, phrase, pos) = hits[0]
        val residue = norm.substring(pos + phrase.text.length)
        if (residue.isNotEmpty() && phrase.extendable) {
            // Unrecognized residue after an extendable stem (e.g. a garbled
            // patient-category qualifier): never guess -> UNKNOWN (ADR-0003).
            return unknown()
        }
        return MatchResult(intent.id, intent.action, 1.0, "exact")
    }

    private fun matchFuzzy(norm: String): MatchResult {
        val gatedThreshold = minOf(100, registry.fuzzy_threshold + registry.gated_bonus)
        var bestScore = 0.0
        var bestHit: Triple<Double, CompiledIntent, CompiledPhrase>? = null
        for (intent in registry.intents) {
            for (phrase in intent.phrases) {
                val whole = phrase.gated || phrase.extendable || norm.length <= phrase.text.length
                val score = if (whole) {
                    ThaiText.ratio(phrase.text, norm)
                } else {
                    ThaiText.partialRatio(phrase.text, norm)
                }
                val required =
                    if (phrase.gated || phrase.extendable) gatedThreshold.toDouble()
                    else registry.fuzzy_threshold.toDouble()
                if (score > bestScore) bestScore = score
                if (score >= required && (bestHit == null || score > bestHit!!.first)) {
                    bestHit = Triple(score, intent, phrase)
                }
            }
        }
        val hit = bestHit
        return if (hit != null) {
            MatchResult(hit.second.id, hit.second.action, round4(hit.first / 100.0), "fuzzy")
        } else {
            unknown(round4(bestScore / 100.0))
        }
    }

    private fun round4(v: Double): Double = Math.round(v * 10000.0) / 10000.0

    companion object {
        const val UNKNOWN = "UNKNOWN"
    }
}
