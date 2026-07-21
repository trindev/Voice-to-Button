package com.trindev.voicemonitor.ondevice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies the on-device Kotlin matcher against the REAL compiled registry
 * (the same intents_compiled.json shipped in assets), mirroring the backend
 * table tests in backend/tests/test_intent.py so the port stays faithful —
 * including the never-guess-press guards (ambiguity, extendable-stem, gated
 * single tokens).
 */
class OnDeviceMatcherTest {

    private val matcher: OnDeviceMatcher = run {
        // Gradle runs unit tests with the module dir as the working directory.
        val candidates = listOf(
            "src/onDevice/assets/intents_compiled.json",
            "app/src/onDevice/assets/intents_compiled.json",
        )
        val file = candidates.map(::File).firstOrNull { it.exists() }
            ?: error("compiled registry not found; run scripts/compile_intents.py")
        OnDeviceMatcher(CompiledRegistry.parse(file.readText()))
    }

    private fun assertIntent(utterance: String, expected: String) {
        val r = matcher.match(utterance)
        assertEquals(
            "$utterance -> expected $expected, got ${r.intent} (by=${r.matchedBy}, conf=${r.confidence})",
            expected, r.intent,
        )
    }

    @Test fun everyIntentExactPhrase() {
        assertIntent("วัดความดันผู้ใหญ่", "START_BP_ADULT")
        assertIntent("วัดความดันผู้ใหญ่ตัวใหญ่", "START_BP_ADULT_FAT")
        assertIntent("วัดความดันวัยรุ่น", "START_BP_TEEN")
        assertIntent("วัดความดันทารก", "START_BP_INFANT")
        assertIntent("ขนาดคัฟ", "PRESS_CUFF_SIZE")
        assertIntent("เปิดอาร์อาร์", "TOGGLE_RR")
        assertIntent("เปิดอีเคจี", "TOGGLE_EKG")
        assertIntent("เปิดโอทูเอส", "TOGGLE_O2S")
        assertIntent("ปิดเครื่อง", "POWER_OFF")
    }

    @Test fun bareBpMapsToAdultByDesign() {
        assertIntent("วัดความดัน", "START_BP_ADULT")
        assertIntent("เริ่มวัดความดัน", "START_BP_ADULT")
    }

    @Test fun politeParticlesAreStripped() {
        assertIntent("ช่วยวัดความดันผู้ใหญ่หน่อยครับ", "START_BP_ADULT")
        assertIntent("ช่วยวัดความดันทารกหน่อยค่ะ", "START_BP_INFANT")
        assertIntent("ปิดเครื่องด้วยนะคะ", "POWER_OFF")
    }

    @Test fun latinMixedTranscripts() {
        assertIntent("เปิด EKG", "TOGGLE_EKG")
        assertIntent("ปิด rr หน่อย", "TOGGLE_RR")
    }

    @Test fun powerOffShortSynonyms() {
        assertIntent("ออฟ", "POWER_OFF")
        assertIntent("off", "POWER_OFF")
        assertIntent("เพาเวอร์ออฟ", "POWER_OFF")
    }

    @Test fun ambiguousPediatricBpIsUnknown() {
        // Teen vs Infant cuff pressure differs -> must not guess (ADR-0004).
        assertIntent("วัดความดันเด็ก", "UNKNOWN")
    }

    @Test fun garbledQualifierAfterStemIsUnknown() {
        // whisper mishearing "เด็ก" as "ดิก" must not collapse to bare Adult (ADR-0003).
        assertIntent("วัดความดันดิก", "UNKNOWN")
    }

    @Test fun gatedTokenDoesNotHijackLongerUtterance() {
        assertIntent("เปิดออฟฟิศ", "UNKNOWN")
    }

    @Test fun junkIsUnknown() {
        assertIntent("สวัสดีครับ", "UNKNOWN")
        assertIntent("ขอข้าวผัดหนึ่งจาน", "UNKNOWN")
        assertIntent("", "UNKNOWN")
    }

    @Test fun fuzzyNearMissStillMatches() {
        val r = matcher.match("วัดความดังผู้ใหญ่") // ดัง instead of ดัน (STT slip)
        assertEquals("START_BP_ADULT", r.intent)
        assertEquals("fuzzy", r.matchedBy)
        assertTrue(r.confidence > 0.0 && r.confidence < 1.0)
    }

    @Test fun powerOffCarriesConfirmFlag() {
        val r = matcher.match("ปิดเครื่อง")
        assertEquals("POWER_OFF", r.intent)
        assertNotNull(r.action.target)
        assertTrue("POWER_OFF must require confirmation", r.action.confirm)
    }

    @Test fun exactMatchIsFullConfidence() {
        val r = matcher.match("เปิดอีเคจี")
        assertEquals("exact", r.matchedBy)
        assertEquals(1.0, r.confidence, 0.0)
        assertEquals("TOGGLE", r.action.type)
    }
}
