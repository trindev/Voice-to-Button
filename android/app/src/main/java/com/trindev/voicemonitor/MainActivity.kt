package com.trindev.voicemonitor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.trindev.voicemonitor.ui.MonitorApp
import com.trindev.voicemonitor.ui.RecordPermissionSettingsDialog
import com.trindev.voicemonitor.ui.theme.MonitorTheme

/**
 * Single activity hosting the whole Compose UI (spec: single activity, landscape lock
 * is declared in the manifest by module A1).
 *
 * RECORD_AUDIO is requested lazily on the first PTT press: the press that triggers the
 * request does NOT start recording (spec §3.1). A permanently denied permission surfaces
 * an explanation dialog with a shortcut to the app settings screen (spec §7).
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
}
