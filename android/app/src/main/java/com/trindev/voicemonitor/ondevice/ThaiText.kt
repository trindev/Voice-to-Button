package com.trindev.voicemonitor.ondevice

/**
 * Pure-JVM Thai text helpers mirroring the backend matcher's runtime input
 * normalization and RapidFuzz scoring (app/intent/matcher.py). No android.*
 * imports so it is unit-testable headless.
 *
 * The heavy lifting (newmm tokenization, gated/extendable flags) happens at
 * COMPILE time on the phrases (scripts/compile_intents.py); at runtime only
 * the input string needs normalizing, which we approximate faithfully enough
 * for the command vocabulary:
 *  - normalize combining marks (เเ -> แ), drop zero-width chars
 *  - lowercase (so "EKG" matches the phrase "ekg")
 *  - drop all whitespace (equivalent to newmm tokenize + join for Thai)
 *  - strip polite particles as trailing tokens (ครับ/ค่ะ/หน่อย/...), which is
 *    where they occur in real utterances
 */
object ThaiText {

    fun normalizeInput(raw: String, particles: List<String>): String {
        var s = raw.trim()
        // pythainlp.normalize subset: double sara e -> sara ae, strip zero-width.
        s = s.replace("เเ", "แ")
            .replace("​", "")
            .replace("﻿", "")
        s = s.lowercase()
        // newmm tokenize + join drops whitespace; Thai has no word spaces anyway.
        s = s.filterNot { it.isWhitespace() }
        // Strip particles that survive as trailing tokens ("...หน่อยครับ").
        var changed = true
        while (changed) {
            changed = false
            for (p in particles) {
                if (p.isNotEmpty() && s.endsWith(p) && s.length > p.length) {
                    s = s.substring(0, s.length - p.length)
                    changed = true
                }
            }
        }
        return s
    }

    /**
     * RapidFuzz `ratio`: normalized Indel (LCS-based) similarity, 0..100.
     * ratio = 100 * 2*LCS / (len(a)+len(b)); two empty strings score 100.
     */
    fun ratio(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 100.0
        val total = a.length + b.length
        if (total == 0) return 0.0
        return 200.0 * lcs(a, b) / total
    }

    /**
     * RapidFuzz `partial_ratio`: the shorter string is the pattern; return the
     * best [ratio] over sliding windows of the longer string. Close enough to
     * RapidFuzz for the short command phrases (the backend uses this only when
     * the input is strictly longer than a non-gated, non-extendable phrase).
     */
    fun partialRatio(a: String, b: String): Double {
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        val m = shorter.length
        if (m == 0) return if (longer.isEmpty()) 100.0 else 0.0
        if (m == longer.length) return ratio(shorter, longer)
        var best = 0.0
        for (i in 0..(longer.length - m)) {
            val window = longer.substring(i, i + m)
            val r = ratio(shorter, window)
            if (r > best) best = r
            if (best == 100.0) break
        }
        return best
    }

    /** Longest common subsequence length (for the Indel-based ratio). */
    private fun lcs(a: String, b: String): Int {
        val n = a.length
        val mLen = b.length
        var prev = IntArray(mLen + 1)
        var curr = IntArray(mLen + 1)
        for (i in 1..n) {
            for (j in 1..mLen) {
                curr[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1
                else maxOf(prev[j], curr[j - 1])
            }
            val tmp = prev; prev = curr; curr = tmp
            java.util.Arrays.fill(curr, 0)
        }
        return prev[mLen]
    }
}
