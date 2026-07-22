package com.trindev.voicemonitor.state

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trindev.voicemonitor.commands.CatalogEntry
import com.trindev.voicemonitor.commands.CustomCommand
import com.trindev.voicemonitor.commands.CustomCommandStore
import com.trindev.voicemonitor.commands.CustomCommands
import com.trindev.voicemonitor.commands.Gesture
import com.trindev.voicemonitor.commands.InjectionGuard
import com.trindev.voicemonitor.commands.IntentCatalog
import com.trindev.voicemonitor.commands.SavedRegion
import com.trindev.voicemonitor.commands.toActionDto
import com.trindev.voicemonitor.dispatch.CommandDispatcher
import com.trindev.voicemonitor.dispatch.MonitorCallbacks
import com.trindev.voicemonitor.engine.EngineHealth
import com.trindev.voicemonitor.engine.EngineOutcome
import com.trindev.voicemonitor.engine.EngineResult
import com.trindev.voicemonitor.engine.VoiceEngine
import com.trindev.voicemonitor.engine.VoiceEngineFactory
import com.trindev.voicemonitor.net.ActionDto
import com.trindev.voicemonitor.ondevice.CompiledRegistry
import com.trindev.voicemonitor.ondevice.ThaiText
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
import java.util.UUID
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

/**
 * One touch gesture to inject at a fraction-of-root-view point (a region
 * binding fired). The Activity synthesizes the real MotionEvents.
 */
data class GestureEvent(val xPct: Float, val yPct: Float, val gesture: String)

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
    // --- custom command mapping mode (spec: in-app voice command mapping) ---
    /** True while the "tap a button / draw a region, then bind a phrase" mode is active. */
    val mappingMode: Boolean = false,
    /** Non-null means the mapping dialog is open for this button target. */
    val mappingTarget: String? = null,
    /** Non-null means the region dialog is open for this drawn region. */
    val mappingRegionId: String? = null,
    /** True while the full-screen "drag to draw a region" overlay is up. */
    val drawMode: Boolean = false,
    /** Transcript captured by the mapping mic, prefilled into the dialog. */
    val mappingCaptured: String? = null,
    /** Validation / capture error shown in the mapping dialog. */
    val mappingError: String? = null,
    val mappingRecording: Boolean = false,
    val mappingSending: Boolean = false,
    /** User-defined aliases (mirrors [CustomCommandStore.commands]). */
    val customCommands: List<CustomCommand> = emptyList(),
    /** User-drawn regions (mirrors [CustomCommandStore.regions]). */
    val customRegions: List<SavedRegion> = emptyList(),
    /** Normalized builtin phrases per target, for the mapping dialog. */
    val builtinPhrasesByTarget: Map<String, List<String>> = emptyMap(),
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
    private val customStore = CustomCommandStore(app)

    /**
     * Normalization context for the custom-alias pass, loaded once from the
     * compiled registry asset. Null until loaded (the registry is tiny and
     * loads in ms); the alias pass simply passes through until then.
     */
    private data class AliasContext(
        val particles: List<String>,
        /** Every normalized builtin phrase (incl. gated) -> its target. */
        val builtinByPhrase: Map<String, String>,
    )

    @Volatile private var aliasContext: AliasContext? = null

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    /** Emitted after a confirmed power off so the Activity can close the app. */
    private val _exitEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitEvents: SharedFlow<Unit> = _exitEvents.asSharedFlow()

    /** Emitted when a region binding fires; the Activity injects the touch. */
    private val _gestureEvents = MutableSharedFlow<GestureEvent>(extraBufferCapacity = 1)
    val gestureEvents: SharedFlow<GestureEvent> = _gestureEvents.asSharedFlow()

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
        // Compiled registry: source of the particles + builtin phrases the
        // custom-alias layer needs (both flavors bundle it in main assets).
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val json = getApplication<Application>().assets.open(REGISTRY_ASSET)
                    .use { it.readBytes().toString(Charsets.UTF_8) }
                val registry = CompiledRegistry.parse(json)
                val byPhrase = mutableMapOf<String, String>()
                val byTarget = mutableMapOf<String, MutableList<String>>()
                for (intent in registry.intents) {
                    val target = intent.action.target ?: continue
                    for (phrase in intent.phrases) {
                        byPhrase[phrase.text] = target
                        byTarget.getOrPut(target) { mutableListOf() }.add(phrase.text)
                    }
                }
                aliasContext = AliasContext(registry.particles, byPhrase)
                _uiState.update { it.copy(builtinPhrasesByTarget = byTarget) }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to load $REGISTRY_ASSET; custom-alias pass disabled", t)
            }
        }
        // Mirror the persisted custom commands + regions into the UI state.
        viewModelScope.launch {
            customStore.commands.collect { cmds ->
                _uiState.update { it.copy(customCommands = cmds) }
            }
        }
        viewModelScope.launch {
            customStore.regions.collect { regions ->
                _uiState.update { it.copy(customRegions = regions) }
            }
        }
    }

    // ---------------------------------------------------------------- PTT ---

    fun onPttPressed() {
        val state = _uiState.value
        if (state.recording || state.sending) return
        // Never fight the mapping mic over the single AudioRecord.
        if (state.mappingRecording || state.mappingSending) return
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
                if (_uiState.value.mappingMode) {
                    // A main-PTT result racing into mapping mode (whisper
                    // latency is 1–3s) must never press anything — mapping
                    // mode is configuration, not operation.
                    showSnackbar(MSG_MAPPING_BLOCKED)
                    return
                }
                val engineResult = outcome.result
                when (val alias = findAlias(engineResult.transcript)) {
                    is AliasHit.Button -> dispatchButtonAlias(alias.entry, engineResult)
                    is AliasHit.Region -> fireRegionAlias(alias.region, engineResult)
                    null -> {
                        // No alias: the engine result passes through unchanged
                        // (UNKNOWN stays UNKNOWN — never-guess-press intact).
                        _uiState.update {
                            it.copy(
                                lastResult = VoiceResult(
                                    transcript = engineResult.transcript,
                                    intent = engineResult.intent,
                                    confidence = engineResult.confidence,
                                    totalMs = engineResult.totalMs,
                                )
                            )
                        }
                        dispatcher.dispatch(engineResult.action)
                        // Spoken read-back of the understood command (assistant-style).
                        speech.speak(spokenReadback(engineResult.intent))
                    }
                }
            }
            is EngineOutcome.Error -> showSnackbar(outcome.message)
        }
    }

    /** Resolved custom-alias binding: a catalog button or a drawn region. */
    private sealed interface AliasHit {
        data class Button(val entry: CatalogEntry) : AliasHit
        data class Region(val region: SavedRegion) : AliasHit
    }

    /**
     * Custom-alias pass: fires only when the normalized transcript EXACTLY
     * equals a stored custom phrase (whole string, never fuzzy/substring) —
     * the user-explicit mapping wins over the engine intent. Returns null
     * (pass-through) until the registry loads or when the binding's catalog
     * entry / region no longer exists.
     */
    private fun findAlias(transcript: String): AliasHit? {
        val ctx = aliasContext ?: return null
        val normalized = ThaiText.normalizeInput(transcript, ctx.particles)
        val hit = CustomCommands.match(normalized, customStore.commands.value) ?: return null
        return when {
            hit.target != null ->
                IntentCatalog.byTarget(hit.target)?.let { AliasHit.Button(it) }
            hit.regionId != null ->
                customStore.regions.value.firstOrNull { it.id == hit.regionId }
                    ?.let { AliasHit.Region(it) }
            else -> null
        }
    }

    /**
     * Button binding: same overlay/dispatcher/TTS path as a builtin intent.
     * Confirm gates are preserved through the catalog (power_off stays
     * confirm=true and still shows its dialog).
     */
    private fun dispatchButtonAlias(entry: CatalogEntry, engineResult: EngineResult) {
        _uiState.update {
            it.copy(
                lastResult = VoiceResult(
                    transcript = engineResult.transcript,
                    intent = entry.intentId,
                    confidence = 1.0,
                    totalMs = engineResult.totalMs,
                )
            )
        }
        dispatcher.dispatch(entry.toActionDto())
        speech.speak(spokenReadback(entry.intentId))
    }

    /**
     * Region binding: NOT dispatched — a real touch gesture is injected at the
     * region's center instead, so whatever UI sits underneath reacts exactly
     * as if a finger did it (including its own confirm dialogs).
     *
     * Injection guard (ADR-0006): never inject while a confirm dialog is up,
     * during the power-off blackout, or in mapping mode — a synthetic touch
     * could land on a dialog button. The user is asked to retry instead;
     * TTS read-back only accompanies an actually injected gesture.
     */
    private fun fireRegionAlias(region: SavedRegion, engineResult: EngineResult) {
        val state = _uiState.value
        if (!InjectionGuard.allowed(
                dialogVisible = state.confirmAction != null ||
                    state.cuffDialogVisible || state.settingsVisible,
                blackout = state.powerOffBlackout,
                mappingMode = state.mappingMode,
            )
        ) {
            // Blocked: only the snackbar — no overlay result, no TTS, nothing
            // that could read as "the command ran" when no gesture fired.
            showSnackbar(MSG_GESTURE_BLOCKED)
            return
        }
        val gestureThai = Gesture.fromId(region.gesture).thaiLabel
        _uiState.update {
            it.copy(
                lastResult = VoiceResult(
                    transcript = engineResult.transcript,
                    intent = "${region.label} ($gestureThai)",
                    confidence = 1.0,
                    totalMs = engineResult.totalMs,
                )
            )
        }
        _gestureEvents.tryEmit(
            GestureEvent(
                xPct = region.xPct + region.wPct / 2f,
                yPct = region.yPct + region.hPct / 2f,
                gesture = region.gesture,
            )
        )
        speech.speak("$gestureThai ${region.label}")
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
        if (_uiState.value.mappingMode) {
            // Mapping mode: a tap SELECTS the button to bind — never dispatches.
            openMappingFor(target)
            return
        }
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

    // ------------------------------------------------- custom command mapping ---

    /** Opens the "tap a button / draw a region, bind a phrase" mode (from Settings). */
    fun enterMappingMode() {
        _uiState.update { it.copy(mappingMode = true, settingsVisible = false) }
    }

    fun exitMappingMode() {
        closeMappingSheet() // includes the orphan-region auto-delete
        _uiState.update { it.copy(mappingMode = false, drawMode = false) }
    }

    /** Opens the mapping dialog for one button; only meaningful in mapping mode. */
    fun openMappingFor(target: String) {
        _uiState.update {
            it.copy(
                mappingTarget = target,
                mappingRegionId = null,
                mappingCaptured = null,
                mappingError = null,
            )
        }
    }

    /** Opens the region dialog for one drawn region (tap on its chip). */
    fun openRegionDialog(regionId: String) {
        _uiState.update {
            it.copy(
                mappingRegionId = regionId,
                mappingTarget = null,
                mappingCaptured = null,
                mappingError = null,
            )
        }
    }

    fun closeMappingSheet() {
        // A region drawn but closed with zero phrases is useless — drop it.
        val regionId = _uiState.value.mappingRegionId
        if (regionId != null && customStore.commands.value.none { it.regionId == regionId }) {
            customStore.removeRegion(regionId)
        }
        _uiState.update {
            it.copy(
                mappingTarget = null,
                mappingRegionId = null,
                mappingCaptured = null,
                mappingError = null,
            )
        }
    }

    /** Clears the captured transcript once the dialog's text field consumed it. */
    fun consumeMappingCaptured() {
        _uiState.update { it.copy(mappingCaptured = null) }
    }

    // ---- drawn regions ----

    fun startDrawMode() {
        _uiState.update {
            it.copy(drawMode = true, mappingTarget = null, mappingRegionId = null)
        }
    }

    fun cancelDrawMode() {
        _uiState.update { it.copy(drawMode = false) }
    }

    /**
     * A rectangle was drawn (fractions of the root view): persist it with the
     * next free "พื้นที่ N" label and a TAP default, then open its dialog so
     * the user can bind phrases right away.
     */
    fun onRegionDrawn(xPct: Float, yPct: Float, wPct: Float, hPct: Float) {
        val region = SavedRegion(
            id = UUID.randomUUID().toString(),
            label = "พื้นที่ ${nextRegionNumber(customStore.regions.value)}",
            xPct = xPct, yPct = yPct, wPct = wPct, hPct = hPct,
            gesture = Gesture.TAP.name,
        )
        customStore.addRegion(region)
        _uiState.update { it.copy(drawMode = false) }
        openRegionDialog(region.id)
    }

    fun updateRegionLabel(id: String, label: String) {
        customStore.regions.value.firstOrNull { it.id == id }
            ?.let { customStore.updateRegion(it.copy(label = label)) }
    }

    fun updateRegionGesture(id: String, gesture: String) {
        customStore.regions.value.firstOrNull { it.id == id }
            ?.let { customStore.updateRegion(it.copy(gesture = gesture)) }
    }

    /** Deletes the region (commands bound to it cascade in the store). */
    fun removeRegion(id: String) {
        customStore.removeRegion(id)
        _uiState.update {
            if (it.mappingRegionId == id) {
                it.copy(mappingRegionId = null, mappingCaptured = null, mappingError = null)
            } else it
        }
    }

    // ---- phrases ----

    /**
     * Validates and stores [rawPhrase] as an alias for whichever mapping
     * dialog is open (button target or drawn region). Rejections (too short,
     * medically ambiguous, collisions — see [CustomCommands.validate])
     * surface as [MonitorUiState.mappingError].
     */
    fun addCustomCommand(rawPhrase: String) {
        val state = _uiState.value
        val target = state.mappingTarget
        val regionId = state.mappingRegionId
        if (target == null && regionId == null) return
        val ctx = aliasContext
        if (ctx == null) {
            // Registry not loaded yet (startup window) or failed: validating
            // against an empty builtin map would silently skip the collision
            // checks — fail closed and ask the user to retry instead.
            _uiState.update { it.copy(mappingError = MSG_REGISTRY_LOADING) }
            return
        }
        when (val v = CustomCommands.validate(
            rawPhrase, target, ctx.particles, ctx.builtinByPhrase, customStore.commands.value,
        )) {
            is CustomCommands.Validation.Ok -> {
                customStore.addCommand(
                    CustomCommand(
                        phrase = rawPhrase.trim(),
                        normalized = ThaiText.normalizeInput(rawPhrase, ctx.particles),
                        target = target,
                        regionId = regionId,
                    )
                )
                _uiState.update { it.copy(mappingCaptured = null, mappingError = null) }
            }
            is CustomCommands.Validation.Rejected ->
                _uiState.update { it.copy(mappingError = v.message) }
        }
    }

    fun removeCustomCommand(cmd: CustomCommand) {
        customStore.removeCommand(cmd)
    }

    /**
     * One past the highest N currently used by a default "พื้นที่ N" label —
     * numbers freed BELOW the current maximum are never reused (a re-drawn
     * area is a NEW area; reusing "พื้นที่ 1" for a different rectangle while
     * higher numbers exist would mislead).
     */
    private fun nextRegionNumber(regions: List<SavedRegion>): Int {
        val used = regions.mapNotNull {
            Regex("""พื้นที่ (\d+)""").matchEntire(it.label)?.groupValues?.get(1)?.toIntOrNull()
        }
        return (used.maxOrNull() ?: 0) + 1
    }

    /**
     * Mapping-sheet mic: records with the SAME recorder as the main PTT but
     * the transcript only fills the phrase field — no dispatch, no TTS, no
     * lastResult update.
     */
    fun onMappingPttPressed() {
        val state = _uiState.value
        // No-op while the main PTT path (or a previous capture) is in flight.
        if (state.recording || state.sending || state.mappingRecording || state.mappingSending) return
        try {
            recorder.start()
            _uiState.update { it.copy(mappingRecording = true, mappingError = null) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start mapping capture", e)
            _uiState.update { it.copy(mappingRecording = false, mappingError = MSG_RECORD_FAILED) }
        }
    }

    fun onMappingPttReleased() {
        if (!_uiState.value.mappingRecording) return
        val pcm = try {
            recorder.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop mapping capture", e)
            _uiState.update { it.copy(mappingRecording = false, mappingError = MSG_RECORD_FAILED) }
            return
        }
        _uiState.update { it.copy(mappingRecording = false) }
        if (pcm.isEmpty() || recorder.lastDurationMs < PttRecorder.MIN_DURATION_MS) {
            // Same too-short guard as the main PTT path (spec section 3.1).
            _uiState.update { it.copy(mappingError = MSG_TOO_SHORT) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(mappingSending = true) }
            try {
                when (val outcome = engine.recognize(pcm, PttRecorder.SAMPLE_RATE)) {
                    is EngineOutcome.Ok -> {
                        val transcript = outcome.result.transcript.trim()
                        if (transcript.isEmpty()) {
                            _uiState.update { it.copy(mappingError = MSG_MAPPING_NO_SPEECH) }
                        } else {
                            _uiState.update {
                                it.copy(mappingCaptured = transcript, mappingError = null)
                            }
                        }
                    }
                    is EngineOutcome.Error ->
                        _uiState.update { it.copy(mappingError = outcome.message) }
                }
            } finally {
                _uiState.update { it.copy(mappingSending = false) }
            }
        }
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
        const val REGISTRY_ASSET = "intents_compiled.json"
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
        const val MSG_MAPPING_NO_SPEECH = "ไม่ได้ยินเสียง ลองใหม่"
        const val MSG_GESTURE_BLOCKED = "ปิดกล่องโต้ตอบก่อน แล้วลองใหม่"
        const val MSG_MAPPING_BLOCKED = "อยู่ในโหมดตั้งค่าคำสั่งเสียง — ยกเลิกการสั่งงานที่ค้างอยู่"
        const val MSG_REGISTRY_LOADING = "ระบบกำลังโหลดข้อมูลคำสั่ง ลองใหม่อีกครั้ง"
    }
}
