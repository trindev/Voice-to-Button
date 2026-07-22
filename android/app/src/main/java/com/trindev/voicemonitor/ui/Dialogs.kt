package com.trindev.voicemonitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trindev.voicemonitor.R
import com.trindev.voicemonitor.net.ActionDto
import com.trindev.voicemonitor.settings.SettingsStore
import com.trindev.voicemonitor.ui.theme.MonitorColors

/**
 * Generic confirmation gate dialog (spec §4.2). Every action with confirm == true is
 * routed here by the ViewModel before its callback fires — voice and finger presses
 * alike. Currently the only confirming target is power_off.
 */
@Composable
fun ConfirmActionDialog(
    action: ActionDto,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val message = if (action.target == "power_off") {
        "ยืนยันปิดเครื่อง?"
    } else {
        "ยืนยันคำสั่ง ${action.target ?: action.type}?"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(text = "ยืนยัน") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "ยกเลิก") }
        },
    )
}

private val CUFF_SIZES = listOf(
    "S (12-18 cm)",
    "M (18-26 cm)",
    "L (26-35 cm)",
    "XL (35-45 cm)",
)

/**
 * Mock cuff size picker (spec §4.1, PRESS_CUFF_SIZE). Selecting a size has no real
 * effect — any choice simply closes the dialog.
 */
@Composable
fun CuffSizeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Cuff Size") },
        text = {
            Column {
                CUFF_SIZES.forEach { size ->
                    Text(
                        text = size,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onDismiss)
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "mock — no real effect",
                    fontSize = 12.sp,
                    color = MonitorColors.TextDim,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "ปิด") }
        },
    )
}

/**
 * Settings dialog (spec §2): a single Base URL field persisted via [SettingsStore],
 * plus the entry point into the voice-command mapping mode. The current URL is read
 * directly from the store on open (same SharedPreferences the ViewModel persists to
 * through saveBaseUrl).
 */
@Composable
fun SettingsDialog(
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenCommandMapping: () -> Unit = {},
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf(SettingsStore(context).baseUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Settings") },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(text = "Base URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "default: ${SettingsStore.DEFAULT_BASE_URL}",
                    fontSize = 12.sp,
                    color = MonitorColors.TextDim,
                )
                Spacer(modifier = Modifier.height(12.dp))
                // Entry into the "tap a button / draw a region" mapping mode.
                OutlinedButton(
                    onClick = onOpenCommandMapping,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.settings_open_command_mapping))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(url.trim()) }) { Text(text = "Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "Cancel") }
        },
    )
}

/**
 * Shown by [com.trindev.voicemonitor.MainActivity] when RECORD_AUDIO has been
 * permanently denied: explains why the microphone is needed and offers a shortcut
 * to the app settings screen (spec §7).
 */
@Composable
fun RecordPermissionSettingsDialog(
    onOpenAppSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "ต้องการสิทธิ์ไมโครโฟน") },
        text = {
            Text(
                text = "แอพต้องใช้ไมโครโฟนสำหรับสั่งงานด้วยเสียง " +
                    "กรุณาเปิดสิทธิ์ Microphone ในหน้าตั้งค่าแอพ",
            )
        },
        confirmButton = {
            TextButton(onClick = onOpenAppSettings) { Text(text = "ไปที่การตั้งค่า") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "ปิด") }
        },
    )
}
