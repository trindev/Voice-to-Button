package com.trindev.voicemonitor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.trindev.voicemonitor.commands.Gesture
import com.trindev.voicemonitor.ui.MonitorApp
import com.trindev.voicemonitor.ui.RecordPermissionSettingsDialog
import com.trindev.voicemonitor.ui.theme.MonitorTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Single activity hosting the whole Compose UI (spec: single activity, landscape lock
 * is declared in the manifest by module A1).
 *
 * RECORD_AUDIO is requested lazily on the first PTT press: the press that triggers the
 * request does NOT start recording (spec §3.1). A permanently denied permission surfaces
 * an explanation dialog with a shortcut to the app settings screen (spec §7).
 *
 * Region-bound voice commands are replayed here as REAL touch input
 * ([injectGesture]): synthetic MotionEvents dispatched into our own window, so
 * whatever UI sits underneath reacts exactly as if a finger pressed it.
 */
class MainActivity : ComponentActivity() {

    /** Visible when RECORD_AUDIO has been permanently denied ("don't ask again"). */
    private val showPermissionSettingsDialog = mutableStateOf(false)

    private val recordPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                // Permanently denied: the system dialog will not show again, so guide
                // the user to the app settings screen instead.
                showPermissionSettingsDialog.value = true
            }
        }

    private fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Permission gate for push-to-talk. Invokes [onGranted] synchronously when the
     * permission is already held (so a held-down press starts recording immediately);
     * otherwise launches the runtime request and skips recording for this press.
     */
    private fun ensureRecordPermission(onGranted: () -> Unit) {
        if (hasRecordPermission()) {
            onGranted()
        } else {
            recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MonitorTheme {
                MonitorApp(
                    requestRecordPermission = ::ensureRecordPermission,
                    // Confirmed power off closes the app (and removes it from recents).
                    onExit = { finishAndRemoveTask() },
                    onInjectGesture = ::injectGesture,
                )
                if (showPermissionSettingsDialog.value) {
                    RecordPermissionSettingsDialog(
                        onOpenAppSettings = {
                            showPermissionSettingsDialog.value = false
                            openAppSettings()
                        },
                        onDismiss = { showPermissionSettingsDialog.value = false },
                    )
                }
            }
        }
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            ),
        )
    }

    /**
     * Replays one region gesture as real touch input at absolute window
     * pixels (already converted from the Compose root's fractions by
     * MonitorApp, so the draw basis and the injection basis are the same view
     * even when a navigation bar makes the decor larger than the content on
     * Android 8–14). Timing (tap hold, double-tap gap, long-press hold) runs
     * in a lifecycleScope coroutine — the main thread is never blocked.
     *
     * [stillAllowed] is re-checked before EVERY dispatched event: the
     * ViewModel guards at emit time, but a confirm dialog can appear during
     * the up-to ~800ms an injected gesture spans — when that happens an
     * in-flight press is ended with ACTION_CANCEL instead of completing
     * (a synthetic touch must never land under a dialog, ADR-0006).
     */
    private fun injectGesture(x: Float, y: Float, gesture: String, stillAllowed: () -> Boolean) {
        lifecycleScope.launch {
            when (Gesture.fromId(gesture)) {
                Gesture.TAP -> injectTap(x, y, stillAllowed)
                Gesture.DOUBLE_TAP -> {
                    // Two quick taps well inside the system doubleTapTimeout.
                    if (!injectTap(x, y, stillAllowed)) return@launch
                    delay(DOUBLE_TAP_GAP_MS)
                    injectTap(x, y, stillAllowed)
                }
                Gesture.LONG_PRESS -> {
                    if (!stillAllowed()) return@launch
                    val downTime = SystemClock.uptimeMillis()
                    dispatchTouch(MotionEvent.ACTION_DOWN, downTime, x, y)
                    delay(ViewConfiguration.getLongPressTimeout() + LONG_PRESS_MARGIN_MS)
                    endTouch(downTime, x, y, stillAllowed)
                }
            }
        }
    }

    /** One full injected tap. Returns false when the guard blocked it. */
    private suspend fun injectTap(x: Float, y: Float, stillAllowed: () -> Boolean): Boolean {
        if (!stillAllowed()) return false
        val downTime = SystemClock.uptimeMillis()
        dispatchTouch(MotionEvent.ACTION_DOWN, downTime, x, y)
        delay(TAP_HOLD_MS)
        return endTouch(downTime, x, y, stillAllowed)
    }

    /** Ends an in-flight press: UP when still allowed, CANCEL otherwise. */
    private fun endTouch(downTime: Long, x: Float, y: Float, stillAllowed: () -> Boolean): Boolean {
        val allowed = stillAllowed()
        val action = if (allowed) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL
        dispatchTouch(action, downTime, x, y)
        return allowed
    }

    /** Obtains, dispatches, and recycles one synthetic MotionEvent. */
    private fun dispatchTouch(action: Int, downTime: Long, x: Float, y: Float) {
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    private companion object {
        /** Finger-down time of an injected tap. */
        const val TAP_HOLD_MS = 50L

        /** Gap between the two taps of an injected double tap. */
        const val DOUBLE_TAP_GAP_MS = 80L

        /** Held past the system long-press timeout by this margin. */
        const val LONG_PRESS_MARGIN_MS = 150L
    }
}
