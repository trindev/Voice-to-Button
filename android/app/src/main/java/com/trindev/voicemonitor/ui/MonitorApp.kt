package com.trindev.voicemonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trindev.voicemonitor.R
import com.trindev.voicemonitor.commands.InjectionGuard
import com.trindev.voicemonitor.commands.IntentCatalog
import com.trindev.voicemonitor.state.MonitorViewModel
import com.trindev.voicemonitor.ui.theme.MonitorColors
import kotlinx.coroutines.launch

/**
 * Root composable: monitor mock screen + voice layer + mapping-mode layers +
 * dialog layers + power-off blackout.
 *
 * @param requestRecordPermission gate for the first PTT press. Must invoke its callback
 * synchronously when RECORD_AUDIO is already granted, and must NOT invoke it (only ask
 * for the permission) otherwise. Defaults to a pass-through for previews/tests.
 * @param onExit called after a confirmed power off so the host can close the app.
 * @param onInjectGesture called when a region binding fires: the host must replay the
 * given gesture as REAL touch input at absolute window pixels (MainActivity
 * synthesizes MotionEvents on the decor view). The coordinates are converted
 * HERE from region fractions of the Compose root, so drawing and injection
 * share one basis even when a navigation bar makes the decor larger than the
 * content (Android 8–14). [stillAllowed] must be re-checked by the host
 * before every dispatched event — a confirm dialog can appear mid-gesture.
 * Defaults to a no-op for previews/tests.
 */
@Composable
fun MonitorApp(
    requestRecordPermission: (onGranted: () -> Unit) -> Unit = { grant -> grant() },
    onExit: () -> Unit = {},
    onInjectGesture: (
        xPx: Float,
        yPx: Float,
        gesture: String,
        stillAllowed: () -> Boolean,
    ) -> Unit = { _, _, _, _ -> },
) {
    val viewModel: MonitorViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // A confirmed power off closes the app for real (after the blackout fade).
    LaunchedEffect(Unit) {
        viewModel.exitEvents.collect { onExit() }
    }

    // Region bindings: show the "voice finger" at the injection point, then let
    // the host replay the real touch gesture there. Region fractions are
    // resolved against the root Box's own coordinates (not the decor view —
    // the two differ when a navigation bar is present) and handed to the host
    // as absolute window pixels, together with a live guard predicate.
    var fingerFeedback by remember { mutableStateOf<FingerFeedback?>(null) }
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val currentOnInjectGesture by rememberUpdatedState(onInjectGesture)
    val injectionStillAllowed: () -> Boolean = {
        val s = viewModel.uiState.value
        InjectionGuard.allowed(
            dialogVisible = s.confirmAction != null ||
                s.cuffDialogVisible || s.settingsVisible,
            blackout = s.powerOffBlackout,
            mappingMode = s.mappingMode,
        )
    }
    LaunchedEffect(Unit) {
        var nonce = 0L
        viewModel.gestureEvents.collect { event ->
            val coords = rootCoords?.takeIf { it.isAttached } ?: return@collect
            fingerFeedback = FingerFeedback(event.xPct, event.yPct, event.gesture, nonce++)
            val local = Offset(
                event.xPct * coords.size.width,
                event.yPct * coords.size.height,
            )
            val window = coords.localToWindow(local)
            currentOnInjectGesture(window.x, window.y, event.gesture, injectionStillAllowed)
        }
    }

    // One-shot snackbar: consume the message immediately, then show it from an
    // independent scope so clearing the state does not cancel the presentation.
    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        viewModel.consumeSnackbar()
        scope.launch {
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    // True only while a PTT press that actually started recording is held down, so a
    // press that merely triggered the permission request never fires onPttReleased().
    var pttEngaged by remember { mutableStateOf(false) }

    // Same engagement guard for the mapping dialogs' hold-to-talk mic.
    var mappingPttEngaged by remember { mutableStateOf(false) }
    val mappingMicPressed: () -> Unit = {
        requestRecordPermission {
            mappingPttEngaged = true
            viewModel.onMappingPttPressed()
        }
    }
    val mappingMicReleased: () -> Unit = {
        if (mappingPttEngaged) {
            mappingPttEngaged = false
            viewModel.onMappingPttReleased()
        }
    }

    val regionTooSmallMessage = stringResource(R.string.mapping_region_too_small)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootCoords = it },
    ) {
        Scaffold(
            containerColor = MonitorColors.ScreenBackground,
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                MonitorScreen(
                    uiState = uiState,
                    onButtonPressed = viewModel::onButtonPressed,
                    onOpenSettings = viewModel::openSettings,
                )

                // Voice layer floats over the waveform area (left side), clear of the
                // right button column and the bottom toolbar (spec §3.1). Hidden in
                // mapping mode — the mapping dialogs carry their own mic.
                if (!uiState.mappingMode) {
                    VoiceOverlay(
                        recording = uiState.recording,
                        sending = uiState.sending,
                        lastResult = uiState.lastResult,
                        onPttPressed = {
                            requestRecordPermission {
                                pttEngaged = true
                                viewModel.onPttPressed()
                            }
                        },
                        onPttReleased = {
                            if (pttEngaged) {
                                pttEngaged = false
                                viewModel.onPttReleased()
                            }
                        },
                        onReset = viewModel::onReset,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 24.dp, bottom = 64.dp),
                    )
                }
            }
        }

        // ---- Mapping-mode layers (regions + banner; draw overlay on top) ------
        if (uiState.mappingMode && !uiState.drawMode) {
            RegionLayer(
                regions = uiState.customRegions,
                onRegionClick = viewModel::openRegionDialog,
            )
            MappingBanner(
                onDrawRegion = viewModel::startDrawMode,
                onDone = viewModel::exitMappingMode,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
            )
        }
        if (uiState.drawMode) {
            DrawRegionOverlay(
                onCancel = viewModel::cancelDrawMode,
                onRegionDrawn = viewModel::onRegionDrawn,
                onTooSmall = {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            regionTooSmallMessage,
                            duration = SnackbarDuration.Short,
                        )
                    }
                },
            )
        }

        // ---- Voice-finger feedback (draw-only; injected touches pass through) --
        GestureFeedbackOverlay(
            feedback = fingerFeedback,
            onFinished = { fingerFeedback = null },
        )

        // ---- Dialog layers ---------------------------------------------------
        uiState.confirmAction?.let { action ->
            ConfirmActionDialog(
                action = action,
                onConfirm = viewModel::onConfirmAccepted,
                onDismiss = viewModel::onConfirmDismissed,
            )
        }
        if (uiState.cuffDialogVisible) {
            CuffSizeDialog(onDismiss = viewModel::onCuffDialogDismissed)
        }
        if (uiState.settingsVisible) {
            SettingsDialog(
                onSave = { url ->
                    viewModel.saveBaseUrl(url)
                    viewModel.closeSettings()
                },
                onDismiss = viewModel::closeSettings,
                onOpenCommandMapping = viewModel::enterMappingMode,
            )
        }
        uiState.mappingTarget?.let { target ->
            IntentCatalog.byTarget(target)?.let { entry ->
                MappingDialog(
                    entry = entry,
                    builtinPhrases = uiState.builtinPhrasesByTarget[target].orEmpty(),
                    customCommands = uiState.customCommands.filter { it.target == target },
                    captured = uiState.mappingCaptured,
                    error = uiState.mappingError,
                    recording = uiState.mappingRecording,
                    sending = uiState.mappingSending,
                    onConsumeCaptured = viewModel::consumeMappingCaptured,
                    onAddPhrase = viewModel::addCustomCommand,
                    onRemovePhrase = viewModel::removeCustomCommand,
                    onMicPressed = mappingMicPressed,
                    onMicReleased = mappingMicReleased,
                    onClose = viewModel::closeMappingSheet,
                )
            }
        }
        uiState.mappingRegionId?.let { regionId ->
            uiState.customRegions.firstOrNull { it.id == regionId }?.let { region ->
                RegionDialog(
                    region = region,
                    commands = uiState.customCommands.filter { it.regionId == regionId },
                    captured = uiState.mappingCaptured,
                    error = uiState.mappingError,
                    recording = uiState.mappingRecording,
                    sending = uiState.mappingSending,
                    onConsumeCaptured = viewModel::consumeMappingCaptured,
                    onAddPhrase = viewModel::addCustomCommand,
                    onRemovePhrase = viewModel::removeCustomCommand,
                    onMicPressed = mappingMicPressed,
                    onMicReleased = mappingMicReleased,
                    onLabelChange = { viewModel.updateRegionLabel(regionId, it) },
                    onGestureChange = { viewModel.updateRegionGesture(regionId, it) },
                    onDeleteRegion = { viewModel.removeRegion(regionId) },
                    onClose = viewModel::closeMappingSheet,
                )
            }
        }

        // ---- Power-off blackout (topmost layer, swallows all taps) -----------
        if (uiState.powerOffBlackout) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectTapGestures { /* screen is mock-"off": ignore input */ }
                    },
            )
        }
    }
}
