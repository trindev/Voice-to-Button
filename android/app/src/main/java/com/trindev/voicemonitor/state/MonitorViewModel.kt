package com.trindev.voicemonitor.state

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trindev.voicemonitor.dispatch.CommandDispatcher
import com.trindev.voicemonitor.dispatch.MonitorCallbacks
import com.trindev.voicemonitor.engine.EngineHealth
import com.trindev.voicemonitor.engine.EngineOutcome
import com.trindev.voicemonitor.engine.VoiceEngine
import com.trindev.voicemonitor.engine.VoiceEngineFactory
import com.trindev.voicemonitor.net.ActionDto
import com.trindev.voicemonitor.settings.SettingsStore
import com.trindev.voicemonitor.voice.PttRecorder
import com.trindev.voicemonitor.voice.SpeechFeedback
import com.trindev.voicemonitor.voice.WavCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Per-mode mock NIBP ranges (typical values only — demo mock, not clinical). */
private enum class BpMode(
    val inflatePeak: Int,
    val sysRange: IntRange,
    val diaRange: IntRange,
    val pulseRange: IntRange,
) {
    ADULT(180, 112..128, 72..84, 68..80),
    ADULT_FAT(200, 126..142, 80..92, 70..84),
    TEEN(160, 102..116, 64..78, 74..88),
    INFANT(130, 82..98, 50..64, 100..124),
}

/** Last voice request result shown in the overlay panel. */
data class VoiceResult(
    val transcript: String,
    val intent: String,
    val confidence: Double,
    val totalMs: Long,
)

/** Voice-engine health chip state (spec section 3.3). */
enum class HealthState { GREEN, YELLOW, RED }

/** NIBP tile phase (mock live measurement). */
enum class NibpPhase { IDLE, INFLATING, RESULT }

data class MonitorUiState(
    val rrOn: Boolean = true,
    val ekgOn: Boolean = true,
    val o2sOn: Boolean = false,
    /** Mock NIBP measurement: cuff pressure runs up (INFLATING) then a result shows. */
    val nibpPhase: NibpPhase = NibpPhase.IDLE,
    /** Cuff pressure (mmHg) shown while INFLATING. */
    val nibpPressure: Int = 0,
    /** Result systolic/diastolic/pulse (0 = none yet). */
    val nibpSys: Int = 0,
    val nibpDia: Int = 0,
    val nibpPulse: Int = 0,
    /** Live vital numbers tick while true (0 / 0.0 render as "---"). */
    val monitoring: Boolean = false,
    val hr: Int = 0,
    val spo2: Int = 0,
    val awRr: Int = 0,
    val tempC: Double = 0.0,
    /** Full-black overlay shown for 2s after a confirmed power off. */
    val powerOffBlackout: Boolean = false,
    val cuffDialogVisible: Boolean = false,
    /** Non-null means the confirmation dialog is visible for this action. */
    val confirmAction: ActionDto? = null,
    val settingsVisible: Boolean = false,
    /** Result overlay content. */
    val lastResult: VoiceResult? = null,
    /** One-shot message; cleared via [MonitorViewModel.consumeSnackbar]. */
    val snackbarMessage: String? = null,
    val health: HealthState = HealthState.RED,
    val healthDetail: String = "",
    val recording: Boolean = false,
    val sending: Boolean = false,
)

/**
 * Single source of truth for the monitor screen. Owns the settings store,
 * the PTT recorder, the command dispatcher, and a flavor-provided
 * [VoiceEngine] (cloud backend or fully on-device). Finger presses
 * ([onButtonPressed]) and voice results converge on the same dispatcher
 * callbacks — including the central confirm gate for power off.
 */
class MonitorViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore(app)
    private val engine: VoiceEngine = VoiceEngineFactory.create(app, settings)
    private val recorder = PttRecorder()
    private val speech = SpeechFeedback(app)

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    /** Emitted after a confirmed power off so the Activity can close the app. */
    private val _exitEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitEvents: SharedFlow<Unit> = _exitEvents.asSharedFlow()

    /** Callback armed by the confirm gate; fired by [onConfirmAccepted]. */
    private var pendingConfirm: (() -> Unit)? = null
    private var nibpJob: Job? = null
    private var monitoringJob: Job? = null
    private var blackoutJob: Job? = null

    private val dispatcher = CommandDispatcher(
        MonitorCallbacks(
            onStartBpAdult = { startBpMeasurement(BpMode.ADULT) },
            onStartBpAdultFat = { startBpMeasurement(BpMode.ADULT_FAT) },
            onStartBpTeen = { startBpMeasurement(BpMode.TEEN) },
            onStartBpInfant = { startBpMeasurement(BpMode.INFANT) },
            onCuffSize = { _uiState.update { it.copy(cuffDialogVisible = true) } },
            onRrToggle = { _uiState.update { it.copy(rrOn = !it.rrOn) } },
            onEkgToggle = { _uiState.update { it.copy(ekgOn = !it.ekgOn) } },
            onO2sToggle = { _uiState.update { it.copy(o2sOn = !it.o2sOn) } },
            onPowerOff = ::performPowerOff,
            onUnknown = { showSnackbar(MSG_UNKNOWN) },
            onUnsupported = { action ->
                Log.w(TAG, "Unsupported action: type=${action.type} target=${action.target}")
                showSnackbar(MSG_UNSUPPORTED)
            },
            requestConfirm = ::requestConfirm,
        )
    )

    init {
        // Health polling loop: every 10s while the scope is alive (spec section 3.3).
        // For the on-device engine status() is instant; for cloud it is a healthz call.
        viewModelScope.launch {
            while (isActive) {
                pollHealthOnce()
                delay(HEALTH_POLL_INTERVAL_MS)
            }
        }
    }

    // ---------------------------------------------------------------- PTT ---

    fun onPttPressed() {
        val state = _uiState.value
        if (state.recording || state.sending) return
        try {
            recorder.start()
            _uiState.update { it.copy(recording = true) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start recording", e)
            _uiState.update { it.copy(recording = false) }
            showSnackbar(MSG_RECORD_FAILED)
        }
    }

    fun onPttReleased() {
        if (!_uiState.value.recording) return
        val pcm = try {
            recorder.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop recording", e)
            _uiState.update { it.copy(recording = false) }
            showSnackbar(MSG_RECORD_FAILED)
            return
        }
        _uiState.update { it.copy(recording = false) }
        if (pcm.isEmpty() || recorder.lastDurationMs < PttRecorder.MIN_DURATION_MS) {
            // Too short: discard, never send (spec section 3.1).
            showSnackbar(MSG_TOO_SHORT)
            return
        }
        recognize(pcm)
    }

    /** Sends the bundled golden fixture through the exact same path as PTT. */
    fun onReplayGolden() {
        val state = _uiState.value
        if (state.sending || state.recording) return
        viewModelScope.launch {
            _uiState.update { it.copy(sending = true) }
            try {
                val pcm = withContext(Dispatchers.IO) {
                    val wav = getApplication<Application>().assets.open(GOLDEN_ASSET)
                        .use { it.readBytes() }
                    WavCodec.wavToPcm(wav)
                }
                handleOutcome(engine.recognize(pcm, PttRecorder.SAMPLE_RATE))
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read $GOLDEN_ASSET from assets", e)
                showSnackbar(MSG_SEND_FAILED)
            } finally {
                _uiState.update { it.copy(sending = false) }
            }
        }
    }

    private fun recognize(pcm: ByteArray) {
        if (_uiState.value.sending) return
        viewModelScope.launch {
            _uiState.update { it.copy(sending = true) }
            try {
                handleOutcome(engine.recognize(pcm, PttRecorder.SAMPLE_RATE))
            } finally {
                // Always release the loading state (spec section 5.2).
                _uiState.update { it.copy(sending = false) }
            }
        }
    }

    private fun handleOutcome(outcome: EngineOutcome) {
        when (outcome) {
            is EngineOutcome.Ok -> {
                val result = outcome.result
                _uiState.update {
                    it.copy(
                        lastResult = VoiceResult(
                            transcript = result.transcript,
                            intent = result.intent,
                            confidence = result.confidence,
                            totalMs = result.totalMs,
                        )
                    )
                }
                dispatcher.dispatch(result.action)
                // Spoken read-back of the understood command (assistant-style).
                speech.speak(spokenReadback(result.intent))
            }
            is EngineOutcome.Error -> showSnackbar(outcome.message)
        }
    }

    /** Thai phrase spoken back to confirm the recognized command. */
    private fun spokenReadback(intent: String): String = when (intent) {
        "START_BP_ADULT" -> "วัดความดันผู้ใหญ่"
        "START_BP_ADULT_FAT" -> "วัดความดันผู้ใหญ่ตัวใหญ่"
        "START_BP_TEEN" -> "วัดความดันวัยรุ่น"
        "START_BP_INFANT" -> "วัดความดันทารก"
        "PRESS_CUFF_SIZE" -> "เปลี่ยนขนาดคัฟ"
        "TOGGLE_RR" -> "สลับการวัดการหายใจ"
        "TOGGLE_EKG" -> "สลับอีเคจี"
        "TOGGLE_O2S" -> "สลับออกซิเจน"
        "POWER_OFF" -> "ยืนยันการปิดเครื่อง"
        else -> "ไม่เข้าใจคำสั่ง กรุณาพูดอีกครั้ง"
    }

    // ------------------------------------------------------- finger presses ---

    /**
     * Finger path: buttons call this with their target id. Synthesizes the
     * matching action and runs it through the SAME dispatcher as voice —
     * including the confirm gate for power_off (spec sections 1.5 / 4.2).
     */
    fun onButtonPressed(target: String) {
        val action = when (target) {
            "rr", "ekg", "o2s" -> ActionDto(type = "TOGGLE", target = target)
            "power_off" -> ActionDto(type = "PRESS", target = target, confirm = true)
            else -> ActionDto(type = "PRESS", target = target)
        }
        dispatcher.dispatch(action)
    }

    // --------------------------------------------------------- confirm gate ---

    private fun requestConfirm(action: ActionDto, onConfirm: () -> Unit) {
        pendingConfirm = onConfirm
        _uiState.update { it.copy(confirmAction = action) }
    }

    fun onConfirmAccepted() {
        val run = pendingConfirm
        pendingConfirm = null
        _uiState.update { it.copy(confirmAction = null) }
        run?.invoke()
    }

    fun onConfirmDismissed() {
        pendingConfirm = null
        _uiState.update { it.copy(confirmAction = null) }
    }

    // ------------------------------------------------------- button effects ---

    /**
     * Mock NIBP measurement that feels like the real device: the cuff pressure
     * runs UP (INFLATING) then settles to a plausible reading for the selected
     * patient mode, and the live vital numbers start ticking. Not real data —
     * this is a demo mock (see the disclaimer in the app spec).
     */
    private fun startBpMeasurement(mode: BpMode) {
        nibpJob?.cancel()
        startMonitoring()
        nibpJob = viewModelScope.launch {
            _uiState.update {
                it.copy(nibpPhase = NibpPhase.INFLATING, nibpSys = 0, nibpDia = 0, nibpPressure = 0)
            }
            // Cuff inflation: pressure climbs toward the mode's peak.
            for (i in 1..INFLATE_STEPS) {
                val p = (mode.inflatePeak * i / INFLATE_STEPS) + Random.nextInt(-2, 3)
                _uiState.update { it.copy(nibpPressure = p.coerceAtLeast(0)) }
                delay(INFLATE_STEP_MS)
            }
            delay(300) // brief settle while "reading"
            val pulse = mode.pulseRange.random()
            _uiState.update {
                it.copy(
                    nibpPhase = NibpPhase.RESULT,
                    nibpSys = mode.sysRange.random(),
                    nibpDia = mode.diaRange.random(),
                    nibpPulse = pulse,
                    hr = pulse,
                )
            }
        }
    }

    /** Start the live-vitals ticker (HR/SpO2/awRR/T) once; idempotent. */
    private fun startMonitoring() {
        if (monitoringJob?.isActive == true) return
        _uiState.update {
            it.copy(
                monitoring = true,
                hr = if (it.hr == 0) 74 else it.hr,
                spo2 = 98,
                awRr = 17,
                tempC = 36.8,
            )
        }
        monitoringJob = viewModelScope.launch {
            while (isActive) {
                delay(VITALS_TICK_MS)
                _uiState.update {
                    it.copy(
                        hr = wander(it.hr, 58, 112, 2),
                        spo2 = wander(it.spo2, 95, 99, 1),
                        awRr = wander(it.awRr, 12, 22, 1),
                        tempC = wander((it.tempC * 10).toInt(), 363, 373, 1) / 10.0,
                    )
                }
            }
        }
    }

    /** Small clamped random walk for a live vital value. */
    private fun wander(value: Int, lo: Int, hi: Int, step: Int): Int =
        (value + Random.nextInt(-step, step + 1)).coerceIn(lo, hi)

    private fun performPowerOff() {
        blackoutJob?.cancel()
        _uiState.update { it.copy(powerOffBlackout = true) }
        blackoutJob = viewModelScope.launch {
            // Mock "powering off" fade, then actually close the app for real.
            delay(BLACKOUT_MS)
            _exitEvents.tryEmit(Unit)
        }
    }

    /**
     * Clear the mock measurement back to the idle "---" state and stop the
     * live vitals/waveforms (replaces the old Replay button).
     */
    fun onReset() {
        nibpJob?.cancel()
        monitoringJob?.cancel()
        _uiState.update {
            it.copy(
                nibpPhase = NibpPhase.IDLE,
                nibpPressure = 0,
                nibpSys = 0,
                nibpDia = 0,
                nibpPulse = 0,
                monitoring = false,
                hr = 0,
                spo2 = 0,
                awRr = 0,
                tempC = 0.0,
                lastResult = null,
            )
        }
    }

    // ------------------------------------------------------------- dialogs ---

    fun onCuffDialogDismissed() {
        _uiState.update { it.copy(cuffDialogVisible = false) }
    }

    fun openSettings() {
        _uiState.update { it.copy(settingsVisible = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(settingsVisible = false) }
    }

    fun saveBaseUrl(url: String) {
        settings.baseUrl = url
        _uiState.update { it.copy(settingsVisible = false) }
        // Re-check health right away (matters for the cloud engine).
        viewModelScope.launch { pollHealthOnce() }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    // -------------------------------------------------------------- health ---

    private suspend fun pollHealthOnce() {
        val status = engine.status()
        val mapped = when (status.health) {
            EngineHealth.GREEN -> HealthState.GREEN
            EngineHealth.YELLOW -> HealthState.YELLOW
            EngineHealth.RED -> HealthState.RED
        }
        _uiState.update { it.copy(health = mapped, healthDetail = status.detail) }
    }

    // ------------------------------------------------------------- cleanup ---

    override fun onCleared() {
        if (recorder.isRecording) {
            runCatching { recorder.stop() }
        }
        runCatching { engine.close() }
        runCatching { speech.shutdown() }
        super.onCleared()
    }

    private companion object {
        const val TAG = "MonitorViewModel"
        const val GOLDEN_ASSET = "golden.wav"
        const val HEALTH_POLL_INTERVAL_MS = 10_000L
        const val INFLATE_STEPS = 22
        const val INFLATE_STEP_MS = 90L
        const val VITALS_TICK_MS = 1_000L
        const val BLACKOUT_MS = 1_500L

        // User-facing voice-layer messages that are engine-independent
        // (Thai per spec sections 3.1, 4.4). Engine-specific errors (network,
        // model-not-ready, STT failure) are localized inside each engine.
        const val MSG_TOO_SHORT = "สั้นเกินไป ลองใหม่"
        const val MSG_UNKNOWN = "ไม่เข้าใจคำสั่ง กรุณาระบุ เช่น วัดความดันทารก"
        const val MSG_UNSUPPORTED = "คำสั่งนี้ยังไม่รองรับ"
        const val MSG_RECORD_FAILED = "อัดเสียงไม่สำเร็จ ลองใหม่"
        const val MSG_SEND_FAILED = "ส่งเสียงไม่สำเร็จ ลองอัดใหม่"
    }
}
