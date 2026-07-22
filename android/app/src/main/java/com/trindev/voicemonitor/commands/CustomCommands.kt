package com.trindev.voicemonitor.commands

import com.trindev.voicemonitor.ondevice.ThaiText
import kotlinx.serialization.Serializable

/**
 * Touch gesture a region binding replays, JS-event style. Stored as the enum
 * name string inside [SavedRegion.gesture]; Thai labels are what the mapping
 * UI and the spoken read-back use.
 */
enum class Gesture(val thaiLabel: String) {
    TAP("แตะ"),
    DOUBLE_TAP("แตะสองครั้ง"),
    LONG_PRESS("กดค้าง");

    companion object {
        /** Parses a stored gesture id; unknown values degrade to TAP (never crash). */
        fun fromId(id: String): Gesture = entries.firstOrNull { it.name == id } ?: TAP
    }
}

/**
 * A user-drawn screen region: position/size as fractions (0..1) of the root
 * view, plus the [Gesture] injected at its center when a bound phrase fires.
 */
@Serializable
data class SavedRegion(
    val id: String,
    val label: String,
    val xPct: Float,
    val yPct: Float,
    val wPct: Float,
    val hPct: Float,
    val gesture: String,
)

/**
 * One user-defined voice alias: [phrase] as typed/spoken (shown in the UI),
 * [normalized] via [ThaiText.normalizeInput] (used for matching). Bound to
 * EXACTLY ONE of a catalog [target] button id or a [SavedRegion] by [regionId].
 */
@Serializable
data class CustomCommand(
    val phrase: String,
    val normalized: String,
    val target: String? = null,
    val regionId: String? = null,
) {
    init {
        require((target == null) != (regionId == null)) {
            "exactly one of target/regionId must be set"
        }
    }
}

/**
 * Pure-JVM validation + matching for user-defined command aliases
 * (no android.* imports so it is unit-testable headless).
 *
 * Custom commands are an EXACT-MATCH alias layer on top of the engine result:
 * an alias fires only when the whole normalized transcript equals a stored
 * normalized phrase — never fuzzy, never substring — so the never-guess-press
 * principle stays intact (the backend matcher and OnDeviceMatcher are not
 * touched).
 */
object CustomCommands {

    /**
     * Medically ambiguous phrases that must never be bindable (ADR-0004):
     * "เด็ก" could mean Teen or Infant and the cuff pressures differ.
     * Values are normalized forms; [isAmbiguousPediatricBp] additionally
     * rejects the whole phrase CLASS, not just these literals.
     */
    val AMBIGUOUS_BLOCKLIST: Set<String> = setOf("วัดความดันเด็ก", "บีพีเด็ก")

    /** BP words + disambiguating qualifiers for the pediatric class rule. */
    private val BP_WORDS = listOf("ความดัน", "บีพี", "bp")
    private val PEDIATRIC_QUALIFIERS = listOf("เด็กโต", "เด็กเล็ก", "ทารก", "วัยรุ่น")

    /**
     * Class rule behind [AMBIGUOUS_BLOCKLIST]: any BP phrase mentioning
     * "เด็ก" without a disambiguating qualifier (โต/เล็ก/ทารก/วัยรุ่น) is
     * Teen-vs-Infant ambiguous — catches variants such as "ความดันเด็ก" or
     * "บีพีของเด็ก" that an exact set would miss (ADR-0004).
     */
    fun isAmbiguousPediatricBp(normalized: String): Boolean =
        "เด็ก" in normalized &&
            BP_WORDS.any { it in normalized } &&
            PEDIATRIC_QUALIFIERS.none { it in normalized }

    sealed class Validation {
        object Ok : Validation()
        data class Rejected(val message: String) : Validation()
    }

    /**
     * Validates [rawPhrase] as a new alias. [bindingTarget] is the catalog
     * target for a button binding, or null for a region binding (regions can
     * never reuse a builtin phrase — no "same target" exemption applies).
     * [builtinByPhrase] maps every normalized builtin phrase (incl. gated)
     * to its target.
     */
    fun validate(
        rawPhrase: String,
        bindingTarget: String?,
        particles: List<String>,
        builtinByPhrase: Map<String, String>,
        existing: List<CustomCommand>,
    ): Validation {
        val n = ThaiText.normalizeInput(rawPhrase, particles)
        if (n.isBlank() || n.length < 2) {
            return Validation.Rejected("คำสั่งสั้นเกินไป (อย่างน้อย 2 ตัวอักษร)")
        }
        if (n in AMBIGUOUS_BLOCKLIST || isAmbiguousPediatricBp(n)) {
            return Validation.Rejected(
                "คำนี้กำกวมทางการแพทย์ (วัยรุ่นหรือทารก?) — กรุณาระบุให้ชัด เช่น วัดความดันวัยรุ่น"
            )
        }
        val builtinTarget = builtinByPhrase[n]
        if (builtinTarget != null) {
            return if (bindingTarget != null && builtinTarget == bindingTarget) {
                Validation.Rejected("เป็นคำสั่งมาตรฐานอยู่แล้ว ไม่ต้องเพิ่ม")
            } else {
                Validation.Rejected("ชนกับคำสั่งมาตรฐานของปุ่มอื่น")
            }
        }
        if (existing.any { it.normalized == n }) {
            return Validation.Rejected("คำนี้ถูกใช้แล้ว — ลบของเดิมก่อน")
        }
        return Validation.Ok
    }

    /**
     * Exact whole-string equality ONLY — no fuzzy, no substring — against the
     * already-normalized input (never-guess-press).
     */
    fun match(normalizedInput: String, commands: List<CustomCommand>): CustomCommand? =
        commands.firstOrNull { it.normalized == normalizedInput }

    /**
     * Cascade rule for deleting a region: every command bound to it goes too
     * (pure so it is unit-testable; the store applies it on removeRegion).
     */
    fun withoutRegion(commands: List<CustomCommand>, regionId: String): List<CustomCommand> =
        commands.filterNot { it.regionId == regionId }
}
