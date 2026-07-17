package com.trindev.voicemonitor.dispatch

import com.trindev.voicemonitor.net.ActionDto

/**
 * The single set of callbacks shared by the voice path and the finger path.
 * UI buttons and voice-dispatched actions converge on these — the logic behind
 * a button press exists exactly once (spec section 1.5).
 */
data class MonitorCallbacks(
    val onStartBpAdult: () -> Unit,
    val onStartBpAdultFat: () -> Unit,
    val onStartBpTeen: () -> Unit,
    val onStartBpInfant: () -> Unit,
    val onCuffSize: () -> Unit,
    val onRrToggle: () -> Unit,
    val onEkgToggle: () -> Unit,
    val onO2sToggle: () -> Unit,
    val onPowerOff: () -> Unit,
    /** Intent UNKNOWN / action type NONE — never press anything (never-guess-press). */
    val onUnknown: () -> Unit,
    /** HTTP 200 but unmapped target — log + toast, no crash. */
    val onUnsupported: (ActionDto) -> Unit,
    /** Generic confirm gate: show dialog, invoke the callback only on user confirm. */
    val requestConfirm: (ActionDto, () -> Unit) -> Unit,
)

/**
 * Maps a backend action {type, target, confirm} onto the shared button callbacks.
 *
 * Pure JVM (no android imports) so unit tests run headless.
 *
 * Safety rules enforced here:
 * - NONE/null resolves to [MonitorCallbacks.onUnknown] and never presses a button.
 * - Any unmapped combination resolves to [MonitorCallbacks.onUnsupported] — no crash, no press.
 * - Any mapped action with confirm == true is routed through
 *   [MonitorCallbacks.requestConfirm] BEFORE its callback fires. The gate is
 *   central (driven by the confirm flag), not hardcoded per target.
 */
class CommandDispatcher(private val cb: MonitorCallbacks) {

    fun dispatch(action: ActionDto) {
        val run: () -> Unit = when (action.type to action.target) {
            "PRESS" to "start_bp_adult" -> cb.onStartBpAdult
            "PRESS" to "start_bp_adult_fat" -> cb.onStartBpAdultFat
            "PRESS" to "start_bp_teen" -> cb.onStartBpTeen
            "PRESS" to "start_bp_infant" -> cb.onStartBpInfant
            "PRESS" to "cuff_size" -> cb.onCuffSize
            "TOGGLE" to "rr" -> cb.onRrToggle
            "TOGGLE" to "ekg" -> cb.onEkgToggle
            "TOGGLE" to "o2s" -> cb.onO2sToggle
            "PRESS" to "power_off" -> cb.onPowerOff
            "NONE" to null -> {
                // Never guess-press: acknowledge and stop.
                cb.onUnknown()
                return
            }
            else -> {
                // Unmapped target: report and stop. Confirm gate does not apply —
                // there is nothing to confirm.
                cb.onUnsupported(action)
                return
            }
        }
        if (action.confirm) cb.requestConfirm(action, run) else run()
    }
}
