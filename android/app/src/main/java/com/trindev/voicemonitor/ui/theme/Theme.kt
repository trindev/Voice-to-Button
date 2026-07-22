package com.trindev.voicemonitor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Device-look palette shared across the monitor mock UI.
 * Colors are matched against the reference photo docs/android-ui-ref/S__35872773.jpg.
 */
object MonitorColors {
    // Surfaces
    val ScreenBackground = Color(0xFF000000)
    val TileBackground = Color(0xFF060606)
    val StatusSegment = Color(0xFF141414)
    val TileBorder = Color(0xFF8A8A8A)
    val ThinDivider = Color(0xFF4A4A4A)

    // Top bar
    val VersionChip = Color(0xFFEDEDED)
    val VersionChipText = Color(0xFF333333)
    val BtRed = Color(0xFFFF5147)
    val WifiGreen = Color(0xFF3FD65C)

    // Right button column
    val ButtonGray = Color(0xFF6F6F6F)
    val ButtonGrayOff = Color(0xFF474747)
    val ButtonText = Color(0xFFFFFFFF)
    val ButtonTextDim = Color(0xFFB5B5B5)
    val OffRed = Color(0xFFD8362A)

    // Vital tile label colors
    val NibpRed = Color(0xFFFF4436)
    val HrGreen = Color(0xFF35E06A)
    val SpO2Cyan = Color(0xFF1FE3E3)
    val AwRrYellow = Color(0xFFF2E23C)
    val TempOrange = Color(0xFFFF8B1F)

    // Voice layer
    val HealthGreen = Color(0xFF3FD65C)
    val HealthYellow = Color(0xFFF2C94C)
    val HealthRed = Color(0xFFFF5147)
    val PttIdle = Color(0xFF2F3B44)
    val PttRecording = Color(0xFFE53935)
    val TextDim = Color(0xFFB5B5B5)

    // Custom command mapping mode: button highlights, drawn regions, and the
    // "voice finger" feedback ring all share one bright accent.
    val MappingAccent = Color(0xFF4FC3F7)
}

private val MonitorDarkColorScheme = darkColorScheme(
    primary = MonitorColors.SpO2Cyan,
    onPrimary = Color.Black,
    secondary = MonitorColors.HrGreen,
    onSecondary = Color.Black,
    background = MonitorColors.ScreenBackground,
    onBackground = Color.White,
    surface = Color(0xFF1B1B1B),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFFCCCCCC),
    error = MonitorColors.OffRed,
    onError = Color.White,
)

/**
 * App theme. The target device UI is dark-only, so no light scheme exists on purpose
 * (spec §1: mock of the physical Patient Vital Signs Monitor screen).
 */
@Composable
fun MonitorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MonitorDarkColorScheme,
        content = content,
    )
}
