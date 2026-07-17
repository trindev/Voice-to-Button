package com.trindev.voicemonitor.net

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parsing tests for the API contract v1 payloads (plain JVM, no Android).
 * Bodies are taken verbatim from docs/android-app-spec.md §5.
 */
class ModelsTest {

    @Test
    fun `parses success command response from spec`() {
        val body = """
            {
              "request_id": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
              "transcript": "วัดความดันผู้ใหญ่",
              "intent": "START_BP_ADULT",
              "action": {"type": "PRESS", "target": "start_bp_adult"},
              "confidence": 1.0,
              "timings_ms": {"stt": 1200, "intent": 4, "total": 1250}
            }
        """.trimIndent()

        val response = ApiJson.decodeFromString<CommandResponse>(body)

        assertEquals("3fa85f64-5717-4562-b3fc-2c963f66afa6", response.request_id)
        assertEquals("วัดความดันผู้ใหญ่", response.transcript)
        assertEquals("START_BP_ADULT", response.intent)
        assertEquals("PRESS", response.action.type)
        assertEquals("start_bp_adult", response.action.target)
        assertEquals(1.0, response.confidence, 0.0)
        assertEquals(1200L, response.timings_ms.stt)
        assertEquals(4L, response.timings_ms.intent)
        assertEquals(1250L, response.timings_ms.total)
    }

    @Test
    fun `parses power off body with confirm true and defaults for missing fields`() {
        val body = """
            {
              "intent": "POWER_OFF",
              "action": {"type": "PRESS", "target": "power_off", "confirm": true},
              "confidence": 1.0
            }
        """.trimIndent()

        val response = ApiJson.decodeFromString<CommandResponse>(body)

        assertEquals("POWER_OFF", response.intent)
        assertEquals("PRESS", response.action.type)
        assertEquals("power_off", response.action.target)
        assertTrue(response.action.confirm)
        assertEquals(1.0, response.confidence, 0.0)
        // Fields absent from the body fall back to their declared defaults.
        assertEquals("", response.request_id)
        assertEquals("", response.transcript)
        assertEquals(0L, response.timings_ms.total)
    }

    @Test
    fun `parses error envelope from spec`() {
        val body = """
            {"error": {"code": "INVALID_AUDIO", "message": "expected 16kHz mono PCM16 WAV <= 10s"}}
        """.trimIndent()

        val parsed = ApiJson.decodeFromString<ApiErrorBody>(body)

        assertEquals("INVALID_AUDIO", parsed.error.code)
        assertEquals("expected 16kHz mono PCM16 WAV <= 10s", parsed.error.message)
    }

    @Test
    fun `tolerates unknown extra fields at every level`() {
        val body = """
            {
              "request_id": "abc-123",
              "transcript": "วัดความดันวัยรุ่น",
              "intent": "START_BP_TEEN",
              "action": {"type": "PRESS", "target": "start_bp_teen", "future_flag": 7},
              "confidence": 0.87,
              "timings_ms": {"stt": 900, "intent": 3, "total": 950, "queue": 12},
              "extra_top_level": {"nested": true},
              "another_extra": [1, 2, 3]
            }
        """.trimIndent()

        val response = ApiJson.decodeFromString<CommandResponse>(body)

        assertEquals("START_BP_TEEN", response.intent)
        assertEquals("start_bp_teen", response.action.target)
        assertEquals(0.87, response.confidence, 1e-9)
        assertEquals(950L, response.timings_ms.total)
    }

    @Test
    fun `confirm defaults to false when absent`() {
        val body = """
            {
              "intent": "START_BP_INFANT",
              "action": {"type": "PRESS", "target": "start_bp_infant"},
              "confidence": 0.95
            }
        """.trimIndent()

        val response = ApiJson.decodeFromString<CommandResponse>(body)

        assertFalse(response.action.confirm)
    }

    @Test
    fun `parses unknown intent body with null target`() {
        val body = """
            {
              "request_id": "def-456",
              "transcript": "วัดความดันเด็ก",
              "intent": "UNKNOWN",
              "action": {"type": "NONE", "target": null},
              "confidence": 0.0,
              "timings_ms": {"stt": 800, "intent": 2, "total": 830}
            }
        """.trimIndent()

        val response = ApiJson.decodeFromString<CommandResponse>(body)

        assertEquals("UNKNOWN", response.intent)
        assertEquals("NONE", response.action.type)
        assertNull(response.action.target)
        assertFalse(response.action.confirm)
    }

    @Test
    fun `parses healthz body from spec`() {
        val body = """
            {"status":"ok","engine":"whisper","model":"small","warm":true}
        """.trimIndent()

        val parsed = ApiJson.decodeFromString<HealthzResponse>(body)

        assertEquals("ok", parsed.status)
        assertEquals("whisper", parsed.engine)
        assertEquals("small", parsed.model)
        assertTrue(parsed.warm)
    }
}
