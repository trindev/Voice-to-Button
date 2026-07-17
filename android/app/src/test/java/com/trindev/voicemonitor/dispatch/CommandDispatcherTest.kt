package com.trindev.voicemonitor.dispatch

import com.trindev.voicemonitor.net.ActionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM tests for [CommandDispatcher]: every mapping row fires exactly its
 * callback, the central confirm gate defers callbacks until user confirm,
 * NONE/null never presses anything, and unmapped targets are reported without
 * crashing.
 */
class CommandDispatcherTest {

    /** Records every callback invocation in order. */
    private class Harness {
        val calls = mutableListOf<String>()
        var unsupportedAction: ActionDto? = null
        var confirmRequestedFor: ActionDto? = null
        var pendingConfirm: (() -> Unit)? = null

        val dispatcher = CommandDispatcher(
            MonitorCallbacks(
                onStartBpAdult = { calls += "onStartBpAdult" },
                onStartBpAdultFat = { calls += "onStartBpAdultFat" },
                onStartBpTeen = { calls += "onStartBpTeen" },
                onStartBpInfant = { calls += "onStartBpInfant" },
                onCuffSize = { calls += "onCuffSize" },
                onRrToggle = { calls += "onRrToggle" },
                onEkgToggle = { calls += "onEkgToggle" },
                onO2sToggle = { calls += "onO2sToggle" },
                onPowerOff = { calls += "onPowerOff" },
                onUnknown = { calls += "onUnknown" },
                onUnsupported = { action ->
                    calls += "onUnsupported"
                    unsupportedAction = action
                },
                requestConfirm = { action, onConfirm ->
                    calls += "requestConfirm"
                    confirmRequestedFor = action
                    pendingConfirm = onConfirm
                },
            )
        )
    }

    /** All mapped rows from the contract, paired with their expected callback. */
    private val mappingRows = listOf(
        ActionDto(type = "PRESS", target = "start_bp_adult") to "onStartBpAdult",
        ActionDto(type = "PRESS", target = "start_bp_adult_fat") to "onStartBpAdultFat",
        ActionDto(type = "PRESS", target = "start_bp_teen") to "onStartBpTeen",
        ActionDto(type = "PRESS", target = "start_bp_infant") to "onStartBpInfant",
        ActionDto(type = "PRESS", target = "cuff_size") to "onCuffSize",
        ActionDto(type = "TOGGLE", target = "rr") to "onRrToggle",
        ActionDto(type = "TOGGLE", target = "ekg") to "onEkgToggle",
        ActionDto(type = "TOGGLE", target = "o2s") to "onO2sToggle",
        ActionDto(type = "PRESS", target = "power_off") to "onPowerOff",
    )

    // ------------------------------------------------------- mapping table ---

    @Test
    fun everyMappingRowFiresExactlyItsCallback() {
        for ((action, expectedCallback) in mappingRows) {
            val h = Harness()
            h.dispatcher.dispatch(action)
            // Exactly one call, to exactly the mapped callback — nothing else,
            // and no confirm gate for confirm=false actions.
            assertEquals("for action $action", listOf(expectedCallback), h.calls)
        }
    }

    // --------------------------------------------------------- confirm gate ---

    @Test
    fun confirmTrueRoutesThroughRequestConfirmBeforeCallbackFires() {
        val h = Harness()
        val action = ActionDto(type = "PRESS", target = "power_off", confirm = true)

        h.dispatcher.dispatch(action)

        // Only the gate fired; the target callback must not have run yet.
        assertEquals(listOf("requestConfirm"), h.calls)
        assertEquals(action, h.confirmRequestedFor)
        assertNotNull(h.pendingConfirm)

        // User confirms -> exactly then the target callback fires.
        h.pendingConfirm!!.invoke()
        assertEquals(listOf("requestConfirm", "onPowerOff"), h.calls)
    }

    @Test
    fun confirmNeverAcceptedNeverFiresTargetCallback() {
        val h = Harness()
        h.dispatcher.dispatch(ActionDto(type = "PRESS", target = "power_off", confirm = true))

        // The confirm callback is never invoked (user cancels / ignores the dialog).
        assertEquals(listOf("requestConfirm"), h.calls)
    }

    @Test
    fun confirmGateIsCentralNotHardcodedToPowerOff() {
        // Any mapped action with confirm=true must pass through the gate.
        val h = Harness()
        val action = ActionDto(type = "TOGGLE", target = "ekg", confirm = true)

        h.dispatcher.dispatch(action)
        assertEquals(listOf("requestConfirm"), h.calls)

        h.pendingConfirm!!.invoke()
        assertEquals(listOf("requestConfirm", "onEkgToggle"), h.calls)
    }

    @Test
    fun powerOffWithoutConfirmFlagFiresDirectly() {
        // The gate is driven by the confirm flag from the backend, not by target.
        val h = Harness()
        h.dispatcher.dispatch(ActionDto(type = "PRESS", target = "power_off", confirm = false))
        assertEquals(listOf("onPowerOff"), h.calls)
    }

    // ----------------------------------------------------- UNKNOWN / NONE ---

    @Test
    fun noneWithNullTargetFiresOnUnknownOnly() {
        val h = Harness()
        h.dispatcher.dispatch(ActionDto(type = "NONE", target = null))
        // Never guess-press: only onUnknown, no button callback, no confirm gate.
        assertEquals(listOf("onUnknown"), h.calls)
        assertNull(h.pendingConfirm)
    }

    @Test
    fun noneWithConfirmFlagStillFiresOnUnknownWithoutConfirmGate() {
        // A confirm dialog for "nothing" must never appear.
        val h = Harness()
        h.dispatcher.dispatch(ActionDto(type = "NONE", target = null, confirm = true))
        assertEquals(listOf("onUnknown"), h.calls)
        assertNull(h.pendingConfirm)
    }

    // ---------------------------------------------------- unmapped targets ---

    @Test
    fun unmappedTargetFiresOnUnsupportedWithTheActionAndDoesNotThrow() {
        val h = Harness()
        val action = ActionDto(type = "PRESS", target = "self_destruct")
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
        assertEquals(action, h.unsupportedAction)
    }

    @Test
    fun mismatchedTypeTargetComboIsUnsupported() {
        // Target is known but the type does not match its mapping row.
        val h = Harness()
        val action = ActionDto(type = "TOGGLE", target = "start_bp_adult")
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
        assertEquals(action, h.unsupportedAction)
    }

    @Test
    fun pressWithNullTargetIsUnsupported() {
        val h = Harness()
        val action = ActionDto(type = "PRESS", target = null)
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
        assertEquals(action, h.unsupportedAction)
    }

    @Test
    fun noneWithNonNullTargetIsUnsupported() {
        // Only the exact NONE/null pair maps to onUnknown.
        val h = Harness()
        val action = ActionDto(type = "NONE", target = "power_off")
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
        assertEquals(action, h.unsupportedAction)
    }

    @Test
    fun unknownTypeIsUnsupported() {
        val h = Harness()
        val action = ActionDto(type = "HOLD", target = "power_off")
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
        assertEquals(action, h.unsupportedAction)
    }

    @Test
    fun typeAndTargetMatchingIsCaseSensitive() {
        // The backend contract is exact lowercase targets / uppercase types.
        val h = Harness()
        val action = ActionDto(type = "press", target = "start_bp_adult")
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
    }

    @Test
    fun unsupportedWithConfirmFlagStillSkipsConfirmGate() {
        // An unmapped action must never open a confirm dialog.
        val h = Harness()
        val action = ActionDto(type = "PRESS", target = "mystery", confirm = true)
        h.dispatcher.dispatch(action)
        assertEquals(listOf("onUnsupported"), h.calls)
        assertNull(h.pendingConfirm)
    }
}
