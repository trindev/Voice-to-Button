package com.trindev.voicemonitor.ondevice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the Thai input normalizer and the RapidFuzz-compatible scorers. */
class ThaiTextTest {

    private val particles = listOf("ครับ", "ค่ะ", "คะ", "นะ", "หน่อย", "ด้วย", "ที")

    @Test fun stripsTrailingParticlesAndSpaces() {
        assertEquals("วัดความดันผู้ใหญ่", ThaiText.normalizeInput("วัดความดันผู้ใหญ่ ครับ", particles))
        assertEquals("ปิดเครื่อง", ThaiText.normalizeInput("ปิดเครื่องด้วยนะคะ", particles))
        assertEquals("เปิดอีเคจี", ThaiText.normalizeInput(" เปิด อีเคจี หน่อย ", particles))
    }

    @Test fun lowercasesLatin() {
        assertEquals("เปิดekg", ThaiText.normalizeInput("เปิด EKG", particles))
    }

    @Test fun ratioIsSymmetricAndBounded() {
        assertEquals(100.0, ThaiText.ratio("ปิดเครื่อง", "ปิดเครื่อง"), 0.0)
        assertEquals(ThaiText.ratio("abc", "abd"), ThaiText.ratio("abd", "abc"), 0.0)
        assertTrue(ThaiText.ratio("วัดความดันผู้ใหญ่", "วัดความดังผู้ใหญ่") > 82.0)
        assertEquals(0.0, ThaiText.ratio("abc", "xyz"), 0.0)
    }

    @Test fun partialRatioFindsBestWindow() {
        // The short pattern appears verbatim inside the longer string -> 100.
        assertEquals(100.0, ThaiText.partialRatio("ekg", "เปิดekgเดี๋ยวนี้"), 0.0)
        assertTrue(ThaiText.partialRatio("วัดความดัน", "ช่วยวัดความดันหน่อย") > 90.0)
    }
}
