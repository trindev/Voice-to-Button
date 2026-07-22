package com.trindev.voicemonitor.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trindev.voicemonitor.state.HealthState
import com.trindev.voicemonitor.state.MonitorUiState
import com.trindev.voicemonitor.state.NibpPhase
import com.trindev.voicemonitor.ui.theme.MonitorColors
import com.trindev.voicemonitor.ui.theme.MonitorTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// Exact action targets from the API contract / backend/intents.yaml — do not rename.
private const val TARGET_START_BP_ADULT = "start_bp_adult"
private const val TARGET_START_BP_ADULT_FAT = "start_bp_adult_fat"
private const val TARGET_START_BP_TEEN = "start_bp_teen"
private const val TARGET_START_BP_INFANT = "start_bp_infant"
private const val TARGET_CUFF_SIZE = "cuff_size"
private const val TARGET_RR = "rr"
private const val TARGET_EKG = "ekg"
private const val TARGET_O2S = "o2s"
private const val TARGET_POWER_OFF = "power_off"

// Mock constants copied from the reference photo (spec §1.2, §1.4, §1.6).
private const val MOCK_MODE = "Adult"
private const val MOCK_BT = "BT NotConnect"
private const val MOCK_WIFI = "WIFI Connected"
private const val MOCK_VERSION = "v.12062026"
private const val MOCK_NIBP_TIME = "14:05 P.M."
private const val MOCK_SERIAL = "60c152992650b9b3"
private const val MOCK_TIMER = "00:02:40"

/**
 * Full-screen mock of the Patient Vital Signs Monitor UI (reference photo
 * docs/android-ui-ref/S__35872773.jpg). Layout: top status bar, waveform placeholder
 * (left), vital tile column (middle-right), 9-button column (right), bottom toolbar.
 */
@Composable
fun MonitorScreen(
    uiState: MonitorUiState,
    onButtonPressed: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MonitorColors.ScreenBackground),
    ) {
        TopStatusBar(
            health = uiState.health,
            healthDetail = uiState.healthDetail,
            onOpenSettings = onOpenSettings,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            WaveformArea(
                uiState = uiState,
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxHeight(),
            )
            VitalTilesColumn(
                uiState = uiState,
                modifier = Modifier
                    .weight(0.26f)
                    .fillMaxHeight(),
            )
            ButtonColumn(
                uiState = uiState,
                onButtonPressed = onButtonPressed,
                modifier = Modifier
                    .weight(0.18f)
                    .fillMaxHeight(),
            )
        }
        BottomToolbar(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Top status bar
// ---------------------------------------------------------------------------

@Composable
private fun TopStatusBar(
    health: HealthState,
    healthDetail: String,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The real date is allowed here (spec §1.2); everything else is a mock constant.
    val today = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date()) }
    Row(
        modifier = modifier.padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusSegment(text = today, modifier = Modifier.weight(1f))
        StatusSegment(text = MOCK_MODE, modifier = Modifier.weight(1f))
        StatusSegment(
            text = MOCK_BT,
            modifier = Modifier.weight(1.2f),
            textColor = MonitorColors.BtRed,
        )
        StatusSegment(
            text = MOCK_WIFI,
            modifier = Modifier.weight(1.2f),
            textColor = MonitorColors.WifiGreen,
        )
        StatusSegment(
            text = MOCK_VERSION,
            modifier = Modifier.weight(1.1f),
            background = MonitorColors.VersionChip,
            textColor = MonitorColors.VersionChipText,
        )
        // Voice-layer additions, rightmost (spec §1.2): backend health chip + settings.
        HealthChip(
            health = health,
            detail = healthDetail,
            modifier = Modifier.weight(1.3f),
        )
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "Settings",
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun StatusSegment(
    text: String,
    modifier: Modifier = Modifier,
    background: Color = MonitorColors.StatusSegment,
    textColor: Color = Color.White,
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = 1.dp)
            .background(background)
            .border(1.dp, MonitorColors.ThinDivider),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HealthChip(
    health: HealthState,
    detail: String,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (health) {
        HealthState.GREEN -> MonitorColors.HealthGreen
        HealthState.YELLOW -> MonitorColors.HealthYellow
        HealthState.RED -> MonitorColors.HealthRed
    }
    val label = when {
        detail.isNotBlank() -> detail
        health == HealthState.GREEN -> "backend ok"
        health == HealthState.YELLOW -> "warming up"
        else -> "offline"
    }
    Row(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = 1.dp)
            .background(MonitorColors.StatusSegment)
            .border(1.dp, MonitorColors.ThinDivider)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------------------
// Waveform placeholder (left, largest area)
// ---------------------------------------------------------------------------

@Composable
private fun WaveformArea(
    uiState: MonitorUiState,
    modifier: Modifier = Modifier,
) {
    // Waveforms scroll only while a measurement is active (monitoring); the ECG and
    // respiration traces additionally follow the EKG/RR toggles so a voice command
    // like "ปิดอีเคจี" visibly flatlines that trace.
    Column(
        modifier = modifier
            .padding(1.dp)
            .background(Color.Black)
            .border(1.dp, MonitorColors.ThinDivider),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            ScrollingWave(
                waveFn = ::plethWave,
                color = MonitorColors.SpO2Cyan,
                active = uiState.monitoring,
                cyclesPerWidth = 4f,
                periodMs = 3600,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = "SpO2/PR",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 14.dp, top = 10.dp),
            )
        }
        HorizontalDivider(color = MonitorColors.ThinDivider, thickness = 1.dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            ScrollingWave(
                waveFn = ::ecgWave,
                color = MonitorColors.HrGreen,
                active = uiState.monitoring && uiState.ekgOn,
                cyclesPerWidth = 4f,
                periodMs = 4200,
                modifier = Modifier.fillMaxSize(),
            )
        }
        HorizontalDivider(color = MonitorColors.ThinDivider, thickness = 1.dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            ScrollingWave(
                waveFn = ::respWave,
                color = MonitorColors.AwRrYellow,
                active = uiState.monitoring && uiState.rrOn,
                cyclesPerWidth = 1.5f,
                periodMs = 6000,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * A continuously scrolling waveform trace. [waveFn] maps a phase in 0..1 (position
 * within one period) to an amplitude in -1..1. When [active] is false a flat baseline
 * is drawn (probe/lead "off"). Mock visuals only.
 */
@Composable
private fun ScrollingWave(
    waveFn: (Float) -> Float,
    color: Color,
    active: Boolean,
    cyclesPerWidth: Float,
    periodMs: Int,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = periodMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f
        if (!active || w <= 0f) {
            drawLine(
                color = color.copy(alpha = 0.35f),
                start = Offset(0f, midY),
                end = Offset(w, midY),
                strokeWidth = 2.5f,
            )
            return@Canvas
        }
        val period = w / cyclesPerWidth
        val shift = phase * period
        val amp = h * 0.36f
        val path = Path()
        var x = 0f
        var started = false
        while (x <= w) {
            val local = (((x + shift) % period) + period) % period / period
            val y = midY - waveFn(local) * amp
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            x += 2f
        }
        drawPath(path = path, color = color, style = Stroke(width = 3f, cap = StrokeCap.Round))
    }
}

// --- Waveform shapes (t in 0..1 within one period -> amplitude -1..1) ---------

private fun gauss(t: Float, mu: Double, sigma: Double): Float {
    val z = (t - mu) / sigma
    return exp(-z * z / 2.0).toFloat()
}

/** Photoplethysmograph: fast systolic upstroke + dicrotic bump, slow decay. */
private fun plethWave(t: Float): Float {
    val main = gauss(t, 0.18, 0.10)
    val dicrotic = 0.35f * gauss(t, 0.44, 0.09)
    return ((main + dicrotic) * 1.3f - 0.45f).coerceIn(-1f, 1f)
}

/** ECG: flat baseline with a P wave, a sharp QRS complex, and a T wave. */
private fun ecgWave(t: Float): Float {
    val p = 0.12f * gauss(t, 0.16, 0.03)
    val q = -0.18f * gauss(t, 0.38, 0.012)
    val r = 1.0f * gauss(t, 0.42, 0.012)
    val s = -0.30f * gauss(t, 0.46, 0.014)
    val tw = 0.22f * gauss(t, 0.62, 0.045)
    return (p + q + r + s + tw).coerceIn(-1f, 1f)
}

/** Respiration: slow smooth sine. */
private fun respWave(t: Float): Float = (sin(t * 2.0 * PI) * 0.8).toFloat()

// ---------------------------------------------------------------------------
// Vital tiles column (middle-right)
// ---------------------------------------------------------------------------

@Composable
private fun VitalTilesColumn(
    uiState: MonitorUiState,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(horizontal = 2.dp)) {
        NibpTile(
            uiState = uiState,
            modifier = Modifier
                .weight(1.35f)
                .fillMaxWidth(),
        )
        VitalTile(
            label = "HR(bpm)",
            labelColor = MonitorColors.HrGreen,
            unit = "/min",
            value = if (uiState.hr > 0) "${uiState.hr}" else "---",
            valueColor = MonitorColors.HrGreen,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
        VitalTile(
            label = "SpO2(%)",
            labelColor = MonitorColors.SpO2Cyan,
            unit = null,
            value = if (uiState.spo2 > 0) "${uiState.spo2}" else "---",
            valueColor = MonitorColors.SpO2Cyan,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
        VitalTile(
            label = "awRR(bpm)",
            labelColor = MonitorColors.AwRrYellow,
            unit = "/min",
            value = if (uiState.awRr > 0) "${uiState.awRr}" else "---",
            valueColor = MonitorColors.AwRrYellow,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
        VitalTile(
            label = "T(°C)",
            labelColor = MonitorColors.TempOrange,
            unit = null,
            value = if (uiState.tempC > 0.0) String.format(Locale.US, "%.1f", uiState.tempC) else "---",
            valueColor = MonitorColors.TempOrange,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}

@Composable
private fun NibpTile(
    uiState: MonitorUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(vertical = 1.dp)
            .background(MonitorColors.TileBackground)
            .border(1.dp, MonitorColors.TileBorder)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "NIBP(mmHg)",
                color = MonitorColors.NibpRed,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.weight(1f))
            ClockGlyph(modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = MOCK_NIBP_TIME,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            when (uiState.nibpPhase) {
                NibpPhase.INFLATING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // Cuff pressure running up — the "เลขวิ่ง" while measuring.
                    Text(
                        text = "${uiState.nibpPressure}",
                        color = MonitorColors.NibpRed,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "กำลังวัด...",
                        color = Color.White,
                        fontSize = 13.sp,
                    )
                }
                NibpPhase.RESULT -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${uiState.nibpSys} / ${uiState.nibpDia}",
                        color = Color.White,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "PR ${uiState.nibpPulse}",
                        color = MonitorColors.NibpRed,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                NibpPhase.IDLE -> Text(
                    text = "--- / ---",
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun VitalTile(
    label: String,
    labelColor: Color,
    unit: String?,
    modifier: Modifier = Modifier,
    value: String = "---",
    valueColor: Color = Color.White,
) {
    Column(
        modifier = modifier
            .padding(vertical = 1.dp)
            .background(MonitorColors.TileBackground)
            .border(1.dp, MonitorColors.TileBorder)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = label,
                color = labelColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.weight(1f))
            if (unit != null) {
                Text(
                    text = unit,
                    color = labelColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = value,
                color = valueColor,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ClockGlyph(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.1f
        drawCircle(
            color = color,
            radius = size.minDimension / 2f - stroke,
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = center,
            end = Offset(center.x, center.y - size.minDimension * 0.26f),
            strokeWidth = stroke,
        )
        drawLine(
            color = color,
            start = center,
            end = Offset(center.x + size.minDimension * 0.2f, center.y),
            strokeWidth = stroke,
        )
    }
}

// ---------------------------------------------------------------------------
// Right button column (9 buttons)
// ---------------------------------------------------------------------------

@Composable
private fun ButtonColumn(
    uiState: MonitorUiState,
    onButtonPressed: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // In mapping mode every bindable button glows with the accent border — a tap
    // then SELECTS the button for phrase binding instead of dispatching it.
    val highlighted = uiState.mappingMode
    Column(modifier = modifier.padding(start = 2.dp, end = 2.dp)) {
        MonitorButton(
            label = "Start BP\nAdult",
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_START_BP_ADULT) },
        )
        MonitorButton(
            label = "Start BP\nAdult Fat",
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_START_BP_ADULT_FAT) },
        )
        MonitorButton(
            label = "Start BP\nTeen",
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_START_BP_TEEN) },
        )
        MonitorButton(
            label = "Start BP\nInFant",
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_START_BP_INFANT) },
        )
        MonitorButton(
            label = "Cuff Size",
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_CUFF_SIZE) },
        )
        ToggleMonitorButton(
            name = "RR",
            on = uiState.rrOn,
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_RR) },
        )
        ToggleMonitorButton(
            name = "EKG",
            on = uiState.ekgOn,
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_EKG) },
        )
        ToggleMonitorButton(
            name = "O2S",
            on = uiState.o2sOn,
            modifier = Modifier.weight(1f),
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_O2S) },
        )
        // Dangerous action: the ViewModel routes this through the same confirm gate
        // as the voice path (never executed without the confirmation dialog).
        MonitorButton(
            label = "OFF",
            modifier = Modifier.weight(1f),
            background = MonitorColors.OffRed,
            fontWeight = FontWeight.Bold,
            highlighted = highlighted,
            onClick = { onButtonPressed(TARGET_POWER_OFF) },
        )
    }
}

@Composable
private fun ToggleMonitorButton(
    name: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    MonitorButton(
        label = if (on) "$name ON" else "$name OFF",
        modifier = modifier,
        background = if (on) MonitorColors.ButtonGray else MonitorColors.ButtonGrayOff,
        textColor = if (on) MonitorColors.ButtonText else MonitorColors.ButtonTextDim,
        highlighted = highlighted,
        onClick = onClick,
    )
}

@Composable
private fun MonitorButton(
    label: String,
    modifier: Modifier = Modifier,
    background: Color = MonitorColors.ButtonGray,
    textColor: Color = MonitorColors.ButtonText,
    fontWeight: FontWeight = FontWeight.SemiBold,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .background(background)
            .then(
                // Mapping mode: bright accent border marks the button as bindable.
                if (highlighted) {
                    Modifier.border(2.dp, MonitorColors.MappingAccent)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 16.sp,
            fontWeight = fontWeight,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp,
        )
    }
}

// ---------------------------------------------------------------------------
// Bottom toolbar (pure placeholder — no voice intent targets this bar)
// ---------------------------------------------------------------------------

@Composable
private fun BottomToolbar(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(Color.Black)
            .padding(1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarCell(modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        ToolbarCell(modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = Icons.Filled.Menu,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        ToolbarCell(modifier = Modifier.weight(1f)) {
            BrightnessGlyph(modifier = Modifier.size(20.dp))
        }
        ToolbarCell(modifier = Modifier.weight(1f)) {
            VolumeGlyph(modifier = Modifier.size(20.dp))
        }
        ToolbarCell(modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = Icons.Filled.Build,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        ToolbarCell(modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        ToolbarCell(modifier = Modifier.weight(1.8f)) {
            Text(
                text = MOCK_SERIAL,
                color = Color.White,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ToolbarCell(modifier = Modifier.weight(1.1f)) {
            Text(
                text = MOCK_TIMER,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ToolbarCell(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = 1.dp)
            .border(1.dp, MonitorColors.ThinDivider),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun BrightnessGlyph(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.2f
        drawCircle(color = color, radius = r)
        val strokeWidth = size.minDimension * 0.08f
        for (i in 0 until 8) {
            val angle = i * Math.PI / 4.0
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            drawLine(
                color = color,
                start = Offset(center.x + dx * r * 1.5f, center.y + dy * r * 1.5f),
                end = Offset(center.x + dx * r * 2.2f, center.y + dy * r * 2.2f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun VolumeGlyph(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val speaker = Path().apply {
            moveTo(w * 0.12f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.38f)
            lineTo(w * 0.56f, h * 0.18f)
            lineTo(w * 0.56f, h * 0.82f)
            lineTo(w * 0.34f, h * 0.62f)
            lineTo(w * 0.12f, h * 0.62f)
            close()
        }
        drawPath(path = speaker, color = color)
        drawArc(
            color = color,
            startAngle = -55f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(w * 0.4f, h * 0.26f),
            size = Size(w * 0.44f, h * 0.48f),
            style = Stroke(width = size.minDimension * 0.09f, cap = StrokeCap.Round),
        )
    }
}

// ---------------------------------------------------------------------------
// Preview
// ---------------------------------------------------------------------------

@Preview(widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun MonitorScreenPreview() {
    MonitorTheme {
        MonitorScreen(
            uiState = MonitorUiState(),
            onButtonPressed = {},
            onOpenSettings = {},
        )
    }
}
