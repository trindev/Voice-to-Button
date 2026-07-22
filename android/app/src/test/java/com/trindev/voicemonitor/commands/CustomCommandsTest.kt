package com.trindev.voicemonitor.commands

import com.trindev.voicemonitor.ondevice.ThaiText
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the custom-alias layer: validation of new phrases
 * (length, medical-ambiguity blocklist, builtin/custom collisions — for both
 * button and region bindings), the exact whole-string matcher (never fuzzy,
 * never substring — the never-guess-press principle), the IntentCatalog
 * mirror of the contract, the gesture spec, persistence round-trips, and the
 * region cascade-delete rule.
 */
class CustomCommandsTest {

    private val particles = listOf("ครับ", "คะ", "ค่ะ", "ด้วย", "ที", "นะ", "หน่อย")

    /** Normalized builtin phrase -> target (subset of the compiled registry). */
    private val builtinByPhrase = mapOf(
        "วัดความดันผู้ใหญ่" to "start_bp_adult",
        "ปิดเครื่อง" to "power_off",
    )

    private fun cmd(phrase: String, target: String) = CustomCommand(
        phrase = phrase,
        normalized = ThaiText.normalizeInput(phrase, particles),
        target = target,
    )

    private fun regionCmd(phrase: String, regionId: String) = CustomCommand(
        phrase = phrase,
        normalized = ThaiText.normalizeInput(phrase, particles),
        regionId = regionId,
    )

    private fun validate(
        rawPhrase: String,
        bindingTarget: String?,
        existing: List<CustomCommand> = emptyList(),
    ): CustomCommands.Validation =
        CustomCommands.validate(rawPhrase, bindingTarget, particles, builtinByPhrase, existing)

    private fun rejectionMessage(v: CustomCommands.Validation): String {
        assertTrue("expected Rejected, got $v", v is CustomCommands.Validation.Rejected)
        return (v as CustomCommands.Validation.Rejected).message
    }

    // ---------------------------------------------------------- validation ---

    @Test fun rejectsBlankPhrase() {
        val msg = rejectionMessage(validate("   ", "rr"))
        assertEquals("คำสั่งสั้นเกินไป (อย่างน้อย 2 ตัวอักษร)", msg)
    }

    @Test fun rejectsSingleCharPhrase() {
        val msg = rejectionMessage(validate("ป", "rr"))
        assertEquals("คำสั่งสั้นเกินไป (อย่างน้อย 2 ตัวอักษร)", msg)
    }

    @Test fun rejectsAmbiguousMedicalPhrases() {
        // Both blocklist values (ADR-0004): Teen or Infant is unclear.
        for (phrase in listOf("วัดความดันเด็ก", "บีพีเด็ก")) {
            val msg = rejectionMessage(validate(phrase, "start_bp_teen"))
            assertTrue("expected ambiguity message for $phrase, got: $msg", "กำกวม" in msg)
        }
    }

    @Test fun blocklistCatchesParticleVariants() {
        // "ครับ" is stripped by normalization, so the blocklist still applies.
        val msg = rejectionMessage(validate("วัดความดันเด็กครับ", "start_bp_infant"))
        assertTrue(msg, "กำกวม" in msg)
    }

    @Test fun blocklistAppliesToRegionBindings() {
        val msg = rejectionMessage(validate("วัดความดันเด็ก", null))
        assertTrue(msg, "กำกวม" in msg)
    }

    @Test fun pediatricClassRuleCatchesVariantsBeyondTheLiteralList() {
        // Any BP phrase mentioning "เด็ก" without a qualifier is ambiguous —
        // not just the two literal blocklist strings (ADR-0004).
        for (phrase in listOf("ความดันเด็ก", "บีพีของเด็ก", "วัดbpเด็ก")) {
            val msg = rejectionMessage(validate(phrase, "start_bp_teen"))
            assertTrue("expected ambiguity message for $phrase, got: $msg", "กำกวม" in msg)
        }
    }

    @Test fun pediatricClassRuleAllowsQualifiedAndNonBpPhrases() {
        // A disambiguating qualifier or the absence of a BP word is fine.
        assertTrue(CustomCommands.validate(
            "ความดันเด็กเล็ก", "start_bp_infant", particles, emptyMap(), emptyList(),
        ) is CustomCommands.Validation.Ok)
        assertTrue(validate("ห้องเด็ก", "cuff_size") is CustomCommands.Validation.Ok)
    }

    // ------------------------------------------------------ injection guard ---

    @Test fun injectionGuardBlocksEachUnsafeState() {
        assertTrue(InjectionGuard.allowed(false, false, false))
        assertTrue(!InjectionGuard.allowed(true, false, false)) // any dialog up
        assertTrue(!InjectionGuard.allowed(false, true, false)) // power-off blackout
        assertTrue(!InjectionGuard.allowed(false, false, true)) // mapping mode
    }

    @Test fun rejectsBuiltinPhraseOfOtherTarget() {
        val msg = rejectionMessage(validate("ปิดเครื่อง", "rr"))
        assertEquals("ชนกับคำสั่งมาตรฐานของปุ่มอื่น", msg)
    }

    @Test fun rejectsBuiltinPhraseOfSameTarget() {
        val msg = rejectionMessage(validate("วัดความดันผู้ใหญ่", "start_bp_adult"))
        assertEquals("เป็นคำสั่งมาตรฐานอยู่แล้ว ไม่ต้องเพิ่ม", msg)
    }

    @Test fun regionBindingRejectsAnyBuiltinPhrase() {
        // No "same target" exemption for regions: any builtin collision fails.
        for (phrase in listOf("วัดความดันผู้ใหญ่", "ปิดเครื่อง")) {
            val msg = rejectionMessage(validate(phrase, null))
            assertEquals("ชนกับคำสั่งมาตรฐานของปุ่มอื่น", msg)
        }
    }

    @Test fun rejectsDuplicateCustomPhraseAnyBinding() {
        val existing = listOf(cmd("ปิดจอ", "power_off"))
        // Same normalized phrase, even for a DIFFERENT target -> rejected.
        val msg = rejectionMessage(validate("ปิดจอครับ", "rr", existing))
        assertEquals("คำนี้ถูกใช้แล้ว — ลบของเดิมก่อน", msg)
        // ... and a region binding cannot reuse it either.
        assertEquals(
            "คำนี้ถูกใช้แล้ว — ลบของเดิมก่อน",
            rejectionMessage(validate("ปิดจอ", null, existing)),
        )
    }

    @Test fun rejectsDuplicateOfRegionBoundPhrase() {
        val existing = listOf(regionCmd("เปิดเมนู", "region-1"))
        val msg = rejectionMessage(validate("เปิดเมนู", "rr", existing))
        assertEquals("คำนี้ถูกใช้แล้ว — ลบของเดิมก่อน", msg)
    }

    @Test fun acceptsFreshPhraseAndNormalizesParticles() {
        val v = validate("ปิดจอครับ", "power_off")
        assertTrue("expected Ok, got $v", v is CustomCommands.Validation.Ok)
        // Stored normalized form drops the trailing particle.
        assertEquals("ปิดจอ", ThaiText.normalizeInput("ปิดจอครับ", particles))
    }

    @Test fun acceptsFreshPhraseForRegionBinding() {
        val v = validate("เปิดเมนูลับ", null)
        assertTrue("expected Ok, got $v", v is CustomCommands.Validation.Ok)
    }

    // ------------------------------------------------------------ matching ---

    @Test fun matchesExactNormalizedPhrase() {
        val commands = listOf(cmd("ปิดจอ", "power_off"))
        val hit = CustomCommands.match(
            ThaiText.normalizeInput("ปิดจอครับ", particles), commands,
        )
        assertEquals("power_off", hit?.target)
    }

    @Test fun matchesRegionBoundPhrase() {
        val commands = listOf(regionCmd("เปิดเมนู", "region-1"))
        val hit = CustomCommands.match(
            ThaiText.normalizeInput("เปิดเมนูครับ", particles), commands,
        )
        assertEquals("region-1", hit?.regionId)
        assertNull(hit?.target)
    }

    @Test fun substringNeverMatches() {
        // Never-guess-press: the custom phrase inside a longer utterance must NOT fire.
        val commands = listOf(cmd("ปิดจอ", "power_off"))
        assertNull(CustomCommands.match(
            ThaiText.normalizeInput("ปิดจอมอนิเตอร์", particles), commands,
        ))
    }

    @Test fun matchesAfterCaseAndSpaceNormalization() {
        val commands = listOf(cmd("เปิดwave", "ekg"))
        val hit = CustomCommands.match(
            ThaiText.normalizeInput("เปิด Wave", particles), commands,
        )
        assertEquals("ekg", hit?.target)
    }

    // -------------------------------------------------------- IntentCatalog ---

    @Test fun catalogHasNineUniqueEntries() {
        assertEquals(9, IntentCatalog.entries.size)
        assertEquals(9, IntentCatalog.entries.map { it.target }.toSet().size)
        assertEquals(9, IntentCatalog.entries.map { it.intentId }.toSet().size)
    }

    @Test fun powerOffRequiresConfirm() {
        val powerOff = IntentCatalog.byTarget("power_off")
        assertEquals(true, powerOff?.confirm)
        // POWER_OFF is the only confirm-gated intent (ADR-0004).
        assertEquals(listOf("POWER_OFF"),
            IntentCatalog.entries.filter { it.confirm }.map { it.intentId })
    }

    @Test fun toActionDtoPreservesShapeAndConfirm() {
        val dto = IntentCatalog.byTarget("power_off")!!.toActionDto()
        assertEquals("PRESS", dto.type)
        assertEquals("power_off", dto.target)
        assertEquals(true, dto.confirm)

        val toggle = IntentCatalog.byTarget("rr")!!.toActionDto()
        assertEquals("TOGGLE", toggle.type)
        assertEquals("rr", toggle.target)
        assertEquals(false, toggle.confirm)
    }

    @Test fun byTargetReturnsNullForUnknown() {
        assertNull(IntentCatalog.byTarget("no_such_button"))
    }

    // ------------------------------------------------------------- gestures ---

    @Test fun gestureThaiLabels() {
        assertEquals("แตะ", Gesture.TAP.thaiLabel)
        assertEquals("แตะสองครั้ง", Gesture.DOUBLE_TAP.thaiLabel)
        assertEquals("กดค้าง", Gesture.LONG_PRESS.thaiLabel)
    }

    @Test fun gestureFromIdParsesAndDegradesToTap() {
        assertEquals(Gesture.LONG_PRESS, Gesture.fromId("LONG_PRESS"))
        // Unknown/corrupt stored value must not crash the alias pass.
        assertEquals(Gesture.TAP, Gesture.fromId("SWIPE_UP"))
    }

    // -------------------------------------------------------- serialization ---

    private val json = Json { ignoreUnknownKeys = true }

    @Test fun commandRoundTripsBothBindingKinds() {
        val button = cmd("ปิดจอ", "power_off")
        assertEquals(button, json.decodeFromString<CustomCommand>(json.encodeToString(button)))

        val region = regionCmd("เปิดเมนู", "region-1")
        assertEquals(region, json.decodeFromString<CustomCommand>(json.encodeToString(region)))
    }

    @Test fun regionRoundTrips() {
        val region = SavedRegion(
            id = "region-1", label = "พื้นที่ 1",
            xPct = 0.25f, yPct = 0.5f, wPct = 0.2f, hPct = 0.1f,
            gesture = Gesture.LONG_PRESS.name,
        )
        assertEquals(region, json.decodeFromString<SavedRegion>(json.encodeToString(region)))
    }

    @Test fun commandRequiresExactlyOneBinding() {
        // Neither binding set -> invalid (construction and decoding alike).
        assertTrue(runCatching {
            json.decodeFromString<CustomCommand>("""{"phrase":"ปิดจอ","normalized":"ปิดจอ"}""")
        }.isFailure)
        // Both bindings set -> invalid.
        assertTrue(runCatching {
            json.decodeFromString<CustomCommand>(
                """{"phrase":"ปิดจอ","normalized":"ปิดจอ","target":"rr","regionId":"region-1"}"""
            )
        }.isFailure)
    }

    // ------------------------------------------------------- cascade delete ---

    @Test fun withoutRegionCascadesOnlyThatRegionsCommands() {
        val commands = listOf(
            cmd("ปิดจอ", "power_off"),
            regionCmd("เปิดเมนู", "region-1"),
            regionCmd("กดตรงนั้น", "region-2"),
        )
        val after = CustomCommands.withoutRegion(commands, "region-1")
        assertEquals(
            listOf("ปิดจอ", "กดตรงนั้น"),
            after.map { it.phrase },
        )
    }
}
