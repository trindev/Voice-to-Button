package com.trindev.voicemonitor.engine

import com.trindev.voicemonitor.net.ActionDto

/**
 * Abstraction over "turn spoken PCM into a monitor command".
 *
 * Two flavors implement this behind the same seam (docs/architecture.md,
 * android-app-spec §10): the `cloud` flavor posts audio to the voice-api
 * backend; the `onDevice` flavor runs whisper + the Thai intent matcher
 * entirely on the device with no network. [MonitorViewModel] depends only
 * on this interface, so the UI, dispatcher, and confirm gate are shared.
 */
interface VoiceEngine {

    /**
     * Recognize [pcm] (16-bit little-endian mono PCM at [sampleRate]) into a
     * monitor command. MUST NOT throw: every failure becomes [EngineOutcome.Error]
     * with a pre-localized (Thai) user-facing message.
     */
    suspend fun recognize(pcm: ByteArray, sampleRate: Int): EngineOutcome

    /** Cheap health probe for the status chip. MUST NOT throw. */
    suspend fun status(): EngineStatus

    /** Release native/network resources. Idempotent. */
    fun close() {}
}

/** One recognized command, ready for the overlay + dispatcher. */
data class EngineResult(
    val transcript: String,
    val intent: String,
    val action: ActionDto,
    val confidence: Double,
    val totalMs: Long,
)

sealed interface EngineOutcome {
    data class Ok(val result: EngineResult) : EngineOutcome

    /** [message] is already localized (Thai) and safe to show in a snackbar. */
    data class Error(val message: String) : EngineOutcome
}

enum class EngineHealth { GREEN, YELLOW, RED }

/** [detail] is shown next to the status chip (e.g. "on-device/whisper-small"). */
data class EngineStatus(val health: EngineHealth, val detail: String)
