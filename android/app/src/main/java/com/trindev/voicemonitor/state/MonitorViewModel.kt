package com.trindev.voicemonitor.state

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trindev.voicemonitor.dispatch.CommandDispatcher
import com.trindev.voicemonitor.dispatch.MonitorCallbacks
import com.trindev.voicemonitor.net.ActionDto
import com.trindev.voicemonitor.net.ApiResult
import com.trindev.voicemonitor.net.CommandResponse
import com.trindev.voicemonitor.net.VoiceApi
import com.trindev.voicemonitor.settings.SettingsStore
import com.trindev.voicemonitor.voice.PttRecorder
import com.trindev.voicemonitor.voice.WavCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Last voice request result shown in the overlay panel. */
data class VoiceResult(
    val transcript: String,
    val intent: String,
    val confidence: Double,
    val totalMs: Long,
)

/** Backend health chip state (spec section 3.3). */
enum class HealthState { GREEN, YELLOW, RED }

data class MonitorUiState(
    val rrOn: Boolean = true,
    val ekgOn: Boolean = true,
    val o2sOn: Boolean = false,
    /** "Measuring..." shown on the NIBP tile for ~5s after any Start BP. */
    val nibpMeasuring: Boolean = false,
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
 * the HTTP client, the PTT recorder, and the command dispatcher. Finger
 * presses ([onButtonPressed]) and voice results converge on the same
 * dispatcher callbacks — including the central confirm gate for power off.
 */
class MonitorViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore(app)
    private val api = VoiceApi(baseUrlProvider = { settings.baseUrl })
    private val recorder = PttRecorder()

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    /** Callback armed by the confirm gate; fired by [onConfirmAccepted]. */
    private var pendingConfirm: (() -> Unit)? = null
    private var nibpJob: Job? = null
    private var blackoutJob: Job? = null

    private val dispatcher = CommandDispatcher(
        MonitorCallbacks(
            onStartBpAdult = ::startNibpMeasuring,
            onStartBpAdultFat = ::startNibpMeasuring,
            onStartBpTeen = ::startNibpMeasuring,
            onStartBpInfant = ::startNibpMeasuring,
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
        sendWav(WavCodec.pcmToWav(pcm))
    }

    /** Sends the bundled golden fixture through the exact same path as PTT. */
    fun onReplayGolden() {
        val state = _uiState.value
        if (state.sending || state.recording) return
        viewModelScope.launch {
            _uiState.update { it.copy(sending = true) }
            try {
                val wavBytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().assets.open(GOLDEN_ASSET).use { it.readBytes() }
                }
                handleCommandResult(api.postCommand(wavBytes))
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read $GOLDEN_ASSET from assets", e)
                showSnackbar(MSG_SEND_FAILED)
            } finally {
                _uiState.update { it.copy(sending = false) }
            }
        }
    }

    private fun sendWav(wavBytes: ByteArray) {
        if (_uiState.value.sending) return
        viewModelScope.launch {
            _uiState.update { it.copy(sending = true) }
            try {
                handleCommandResult(api.postCommand(wavBytes))
            } finally {
                // Always release the PTT loading state (spec section 5.2).
                _uiState.update { it.copy(sending = false) }
            }
        }
    }

    private fun handleCommandResult(result: ApiResult<CommandResponse>) {
        when (result) {
            is ApiResult.Ok -> {
                val response = result.value
                _uiState.update {
                    it.copy(
                        lastResult = VoiceResult(
                            transcript = response.transcript,
                            intent = response.intent,
                            confidence = response.confidence,
                            totalMs = response.timings_ms.total,
                        )
                    )
                }
                dispatcher.dispatch(response.action)
            }
            is ApiResult.Failure -> {
                Log.w(
                    TAG,
                    "Command failed: http=${result.httpCode} code=${result.code} message=${result.message}"
                )
                showSnackbar(failureMessage(result))
            }
            is ApiResult.NetworkError -> {
                Log.w(TAG, "Command network error", result.exception)
                showSnackbar(MSG_CONNECTION_FAILED)
            }
        }
    }

    /** Error-to-UX mapping per spec section 5.2. */
    private fun failureMessage(failure: ApiResult.Failure): String = when {
        failure.code == "MODEL_NOT_READY" || failure.httpCode == 503 -> MSG_MODEL_NOT_READY
        else -> MSG_SEND_FAILED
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

    private fun startNibpMeasuring() {
        nibpJob?.cancel()
        _uiState.update { it.copy(nibpMeasuring = true) }
        nibpJob = viewModelScope.launch {
            delay(NIBP_MEASURING_MS)
            _uiState.update { it.copy(nibpMeasuring = false) }
        }
    }

    private fun performPowerOff() {
        blackoutJob?.cancel()
        _uiState.update { it.copy(powerOffBlackout = true) }
        blackoutJob = viewModelScope.launch {
            delay(BLACKOUT_MS)
            _uiState.update { it.copy(powerOffBlackout = false) }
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
        // Re-check health against the new base URL right away.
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
        when (val result = api.healthz()) {
            is ApiResult.Ok -> {
                val health = result.value
                if (health.warm) {
                    _uiState.update {
                        it.copy(
                            health = HealthState.GREEN,
                            healthDetail = "${health.engine}/${health.model}",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(health = HealthState.YELLOW, healthDetail = HEALTH_DETAIL_LOADING)
                    }
                }
            }
            is ApiResult.Failure -> _uiState.update {
                it.copy(health = HealthState.RED, healthDetail = "HTTP ${result.httpCode}")
            }
            is ApiResult.NetworkError -> _uiState.update {
                it.copy(health = HealthState.RED, healthDetail = HEALTH_DETAIL_OFFLINE)
            }
        }
    }

    // ------------------------------------------------------------- cleanup ---

    override fun onCleared() {
        if (recorder.isRecording) {
            runCatching { recorder.stop() }
        }
        super.onCleared()
    }

    private companion object {
        const val TAG = "MonitorViewModel"
        const val GOLDEN_ASSET = "golden.wav"
        const val HEALTH_POLL_INTERVAL_MS = 10_000L
        const val NIBP_MEASURING_MS = 5_000L
        const val BLACKOUT_MS = 2_000L

        // User-facing voice-layer messages (Thai per spec sections 3.1, 4.4, 5.2).
        const val MSG_TOO_SHORT = "สั้นเกินไป ลองใหม่"
        const val MSG_UNKNOWN = "ไม่เข้าใจคำสั่ง กรุณาระบุ เช่น วัดความดันทารก"
        const val MSG_UNSUPPORTED = "คำสั่งนี้ยังไม่รองรับ"
        const val MSG_MODEL_NOT_READY = "ระบบกำลังเตรียมโมเดล รอสักครู่"
        const val MSG_SEND_FAILED = "ส่งเสียงไม่สำเร็จ ลองอัดใหม่"
        const val MSG_CONNECTION_FAILED = "เชื่อมต่อ backend ไม่ได้ — เช็ค network / Base URL ใน Settings"
        const val MSG_RECORD_FAILED = "อัดเสียงไม่สำเร็จ ลองใหม่"
        const val HEALTH_DETAIL_LOADING = "กำลังโหลดโมเดล"
        const val HEALTH_DETAIL_OFFLINE = "ต่อ backend ไม่ได้"
    }
}
