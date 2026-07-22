package com.trindev.voicemonitor.commands

import com.trindev.voicemonitor.net.ActionDto

/**
 * One canonical monitor intent: the stable id, the button target it presses,
 * and the labels the mapping UI shows for it.
 */
data class CatalogEntry(
    val intentId: String,
    val target: String,
    val actionType: String,
    val confirm: Boolean,
    val buttonLabel: String,
    val thaiName: String,
)

/** Action block for the dispatcher, preserving the confirm gate (ADR-0004). */
fun CatalogEntry.toActionDto(): ActionDto =
    ActionDto(type = actionType, target = target, confirm = confirm)

/**
 * The 9 canonical intents of the Patient Vital Signs Monitor — a client-side
 * mirror of the API contract / intent registry (backend/intents.yaml).
 * Ids, targets, and action types MUST stay in sync with the contract:
 * do not rename.
 */
object IntentCatalog {

    val entries: List<CatalogEntry> = listOf(
        CatalogEntry("START_BP_ADULT", "start_bp_adult", "PRESS", false, "Start BP Adult", "วัดความดันผู้ใหญ่"),
        CatalogEntry("START_BP_ADULT_FAT", "start_bp_adult_fat", "PRESS", false, "Start BP Adult Fat", "วัดความดันผู้ใหญ่ตัวใหญ่"),
        CatalogEntry("START_BP_TEEN", "start_bp_teen", "PRESS", false, "Start BP Teen", "วัดความดันวัยรุ่น"),
        CatalogEntry("START_BP_INFANT", "start_bp_infant", "PRESS", false, "Start BP Infant", "วัดความดันทารก"),
        CatalogEntry("PRESS_CUFF_SIZE", "cuff_size", "PRESS", false, "Cuff Size", "ขนาดคัฟ"),
        CatalogEntry("TOGGLE_RR", "rr", "TOGGLE", false, "RR", "วัดการหายใจ"),
        CatalogEntry("TOGGLE_EKG", "ekg", "TOGGLE", false, "EKG", "คลื่นไฟฟ้าหัวใจ"),
        CatalogEntry("TOGGLE_O2S", "o2s", "TOGGLE", false, "O2S", "ออกซิเจน"),
        CatalogEntry("POWER_OFF", "power_off", "PRESS", true, "OFF", "ปิดเครื่อง"),
    )

    private val index: Map<String, CatalogEntry> = entries.associateBy { it.target }

    fun byTarget(target: String): CatalogEntry? = index[target]
}
