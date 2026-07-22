package com.trindev.voicemonitor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trindev.voicemonitor.R
import com.trindev.voicemonitor.commands.CatalogEntry
import com.trindev.voicemonitor.commands.CustomCommand
import com.trindev.voicemonitor.commands.Gesture
import com.trindev.voicemonitor.commands.SavedRegion
import com.trindev.voicemonitor.ui.theme.MonitorColors
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mapping-mode UI: the banner, the drawn-region layer, the full-screen draw
 * overlay, and the two binding dialogs (button target / drawn region). All of
 * it sits on top of the monitor mock while [com.trindev.voicemonitor.state.MonitorUiState.mappingMode]
 * is active — voice dispatch is disabled in this mode by the ViewModel.
 */

/** A drag smaller than this (either side, raw px) is rejected as accidental. */
private const val MIN_REGION_PX = 48f

private val DASH = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)

// ---------------------------------------------------------------------------
// Banner (top-center while mapping mode is active)
// ---------------------------------------------------------------------------

@Composable
fun MappingBanner(
    onDrawRegion: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.85f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MonitorColors.MappingAccent),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.mapping_banner_text),
                color = Color.White,
                fontSize = 14.sp,
            )
            Spacer(modifier = Modifier.width(10.dp))
            TextButton(onClick = onDrawRegion) {
                Text(
                    text = stringResource(R.string.mapping_draw_new_region),
                    color = MonitorColors.MappingAccent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            TextButton(onClick = onDone) {
                Text(
                    text = stringResource(R.string.mapping_done),
                    color = MonitorColors.HrGreen,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Drawn-region layer (visible while mapping mode is active, outside draw mode)
// ---------------------------------------------------------------------------

/**
 * Renders every saved region as a translucent, dash-outlined rectangle at its
 * fractional position plus a small "label · gesture" chip. Tapping a region
 * opens its dialog; taps outside the rectangles fall through to the screen
 * below (the layer itself has no pointer input).
 */
@Composable
fun RegionLayer(
    regions: List<SavedRegion>,
    onRegionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val parentW = constraints.maxWidth.toFloat()
        val parentH = constraints.maxHeight.toFloat()
        regions.forEach { region ->
            val xPx = (region.xPct * parentW).roundToInt()
            val yPx = (region.yPct * parentH).roundToInt()
            val wDp = with(density) { (region.wPct * parentW).toDp() }
            val hDp = with(density) { (region.hPct * parentH).toDp() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(xPx, yPx) }
                    .size(wDp, hDp)
                    .drawBehind {
                        drawRoundRect(
                            color = MonitorColors.MappingAccent.copy(alpha = 0.15f),
                            cornerRadius = CornerRadius(12f, 12f),
                        )
                        drawRoundRect(
                            color = MonitorColors.MappingAccent,
                            cornerRadius = CornerRadius(12f, 12f),
                            style = Stroke(width = 2.dp.toPx(), pathEffect = DASH),
                        )
                    }
                    .clickable { onRegionClick(region.id) },
            ) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                    color = Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = "${region.label} · ${Gesture.fromId(region.gesture).thaiLabel}",
                        color = MonitorColors.MappingAccent,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Draw overlay (full-screen rubber-band rectangle)
// ---------------------------------------------------------------------------

/**
 * Full-screen "drag to draw a region" layer. It swallows ALL input: plain taps
 * hit the layer and do nothing, a drag rubber-bands the new rectangle. On
 * release the rect is either rejected as too small ([onTooSmall]) or reported
 * as fractions of this overlay's size ([onRegionDrawn]) — the overlay fills
 * the same root box the regions are later rendered (and injected) against.
 */
@Composable
fun DrawRegionOverlay(
    onCancel: () -> Unit,
    onRegionDrawn: (xPct: Float, yPct: Float, wPct: Float, hPct: Float) -> Unit,
    onTooSmall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember { mutableStateOf<Offset?>(null) }
    val currentOnDrawn by rememberUpdatedState(onRegionDrawn)
    val currentOnTooSmall by rememberUpdatedState(onTooSmall)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .pointerInput(Unit) {
                // Consume stray taps so nothing underneath ever reacts.
                detectTapGestures { }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragStart = offset
                        dragCurrent = offset
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        dragCurrent = change.position
                    },
                    onDragCancel = {
                        dragStart = null
                        dragCurrent = null
                    },
                    onDragEnd = {
                        val start = dragStart
                        val end = dragCurrent
                        dragStart = null
                        dragCurrent = null
                        if (start != null && end != null) {
                            val left = min(start.x, end.x)
                            val top = min(start.y, end.y)
                            val w = abs(end.x - start.x)
                            val h = abs(end.y - start.y)
                            if (w < MIN_REGION_PX || h < MIN_REGION_PX) {
                                currentOnTooSmall()
                            } else {
                                currentOnDrawn(
                                    left / size.width,
                                    top / size.height,
                                    w / size.width,
                                    h / size.height,
                                )
                            }
                        }
                    },
                )
            },
    ) {
        // Live rubber-band rectangle while dragging.
        val start = dragStart
        val current = dragCurrent
        if (start != null && current != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topLeft = Offset(min(start.x, current.x), min(start.y, current.y))
                val rectSize = Size(abs(current.x - start.x), abs(current.y - start.y))
                drawRoundRect(
                    color = MonitorColors.MappingAccent.copy(alpha = 0.18f),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = CornerRadius(12f, 12f),
                )
                drawRoundRect(
                    color = MonitorColors.MappingAccent,
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = CornerRadius(12f, 12f),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = DASH),
                )
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.mapping_draw_hint),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onCancel,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            ) {
                Text(text = stringResource(R.string.mapping_cancel), fontSize = 14.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Mapping dialog — button binding
// ---------------------------------------------------------------------------

/**
 * Phrase-binding dialog for one catalog button: read-only builtin phrases,
 * the user's own phrases (with delete), and the shared add row (type or
 * hold-to-talk). Styling follows ui/Dialogs.kt conventions.
 */
@Composable
fun MappingDialog(
    entry: CatalogEntry,
    builtinPhrases: List<String>,
    customCommands: List<CustomCommand>,
    captured: String?,
    error: String?,
    recording: Boolean,
    sending: Boolean,
    onConsumeCaptured: () -> Unit,
    onAddPhrase: (String) -> Unit,
    onRemovePhrase: (CustomCommand) -> Unit,
    onMicPressed: () -> Unit,
    onMicReleased: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = "${entry.buttonLabel} — ${entry.thaiName}") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (entry.confirm) {
                    // Safety caption (ADR-0004): the confirm gate survives aliasing.
                    Text(
                        text = stringResource(R.string.mapping_confirm_caption),
                        fontSize = 12.sp,
                        color = MonitorColors.HealthYellow,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                SectionHeader(text = stringResource(R.string.mapping_builtin_phrases_header))
                builtinPhrases.forEach { phrase ->
                    Text(
                        text = "• $phrase",
                        fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                SectionHeader(text = stringResource(R.string.mapping_custom_phrases_header))
                CustomPhraseRows(commands = customCommands, onRemove = onRemovePhrase)
                Spacer(modifier = Modifier.height(6.dp))
                PhraseAddRow(
                    captured = captured,
                    error = error,
                    recording = recording,
                    sending = sending,
                    customCount = customCommands.size,
                    onConsumeCaptured = onConsumeCaptured,
                    onAdd = onAddPhrase,
                    onMicPressed = onMicPressed,
                    onMicReleased = onMicReleased,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(text = stringResource(R.string.mapping_close)) }
        },
    )
}

// ---------------------------------------------------------------------------
// Region dialog — drawn-region binding
// ---------------------------------------------------------------------------

/**
 * Settings dialog for one drawn region: rename, pick the injected gesture,
 * manage bound phrases (same add row as [MappingDialog]), or delete the region
 * (commands bound to it cascade in the store).
 */
@Composable
fun RegionDialog(
    region: SavedRegion,
    commands: List<CustomCommand>,
    captured: String?,
    error: String?,
    recording: Boolean,
    sending: Boolean,
    onConsumeCaptured: () -> Unit,
    onAddPhrase: (String) -> Unit,
    onRemovePhrase: (CustomCommand) -> Unit,
    onMicPressed: () -> Unit,
    onMicReleased: () -> Unit,
    onLabelChange: (String) -> Unit,
    onGestureChange: (String) -> Unit,
    onDeleteRegion: () -> Unit,
    onClose: () -> Unit,
) {
    // Local echo of the label so typing stays smooth; every edit is pushed
    // straight to the store (no separate save step).
    var label by remember(region.id) { mutableStateOf(region.label) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = stringResource(R.string.mapping_region_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = {
                        label = it
                        onLabelChange(it)
                    },
                    label = { Text(text = stringResource(R.string.mapping_region_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                SectionHeader(text = stringResource(R.string.mapping_gesture_header))
                Spacer(modifier = Modifier.height(4.dp))
                GestureSelector(selected = region.gesture, onSelect = onGestureChange)
                Spacer(modifier = Modifier.height(10.dp))
                SectionHeader(text = stringResource(R.string.mapping_custom_phrases_header))
                CustomPhraseRows(commands = commands, onRemove = onRemovePhrase)
                Spacer(modifier = Modifier.height(6.dp))
                PhraseAddRow(
                    captured = captured,
                    error = error,
                    recording = recording,
                    sending = sending,
                    customCount = commands.size,
                    onConsumeCaptured = onConsumeCaptured,
                    onAdd = onAddPhrase,
                    onMicPressed = onMicPressed,
                    onMicReleased = onMicReleased,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(text = stringResource(R.string.mapping_close)) }
        },
        dismissButton = {
            TextButton(onClick = onDeleteRegion) {
                Text(
                    text = stringResource(R.string.mapping_delete_region),
                    color = MonitorColors.HealthRed,
                )
            }
        },
    )
}

/** Segmented 3-way gesture picker: แตะ / แตะสองครั้ง / กดค้าง. */
@Composable
private fun GestureSelector(
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Gesture.entries.forEachIndexed { index, gesture ->
            val isSelected = gesture.name == selected
            val shape = when (index) {
                0 -> RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
                Gesture.entries.lastIndex -> RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
                else -> RoundedCornerShape(0.dp)
            }
            OutlinedButton(
                onClick = { onSelect(gesture.name) },
                shape = shape,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isSelected) {
                        MonitorColors.MappingAccent.copy(alpha = 0.25f)
                    } else {
                        Color.Transparent
                    },
                    contentColor = if (isSelected) MonitorColors.MappingAccent else MonitorColors.TextDim,
                ),
                border = BorderStroke(
                    1.dp,
                    if (isSelected) MonitorColors.MappingAccent else MonitorColors.ThinDivider,
                ),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(text = gesture.thaiLabel, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = MonitorColors.TextDim,
    )
}

@Composable
private fun CustomPhraseRows(
    commands: List<CustomCommand>,
    onRemove: (CustomCommand) -> Unit,
) {
    if (commands.isEmpty()) {
        Text(
            text = stringResource(R.string.mapping_no_custom_phrases),
            fontSize = 13.sp,
            color = MonitorColors.TextDim,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        return
    }
    commands.forEach { cmd ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = cmd.phrase,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onRemove(cmd) }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.mapping_remove_phrase),
                    tint = MonitorColors.TextDim,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Add-a-phrase row shared by both dialogs: an editable text field (prefilled
 * by the mapping mic capture), the small hold-to-talk button, and "เพิ่ม".
 * Validation errors from the ViewModel appear in red below the row.
 */
@Composable
private fun PhraseAddRow(
    captured: String?,
    error: String?,
    recording: Boolean,
    sending: Boolean,
    customCount: Int,
    onConsumeCaptured: () -> Unit,
    onAdd: (String) -> Unit,
    onMicPressed: () -> Unit,
    onMicReleased: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    // A mic capture lands in the field but stays editable until "เพิ่ม".
    LaunchedEffect(captured) {
        if (captured != null) {
            text = captured
            onConsumeCaptured()
        }
    }
    // A successful add grows the list — clear the field for the next phrase
    // (on rejection the text stays so the user can fix it).
    var lastCount by remember { mutableIntStateOf(customCount) }
    LaunchedEffect(customCount) {
        if (customCount > lastCount) text = ""
        lastCount = customCount
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(text = stringResource(R.string.mapping_phrase_field_label)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        MappingMicButton(
            recording = recording,
            sending = sending,
            onPressed = onMicPressed,
            onReleased = onMicReleased,
        )
        Spacer(modifier = Modifier.width(4.dp))
        TextButton(
            onClick = { onAdd(text) },
            enabled = text.isNotBlank() && !sending && !recording,
        ) {
            Text(text = stringResource(R.string.mapping_add))
        }
    }
    if (error != null) {
        Text(
            text = error,
            fontSize = 12.sp,
            color = MonitorColors.HealthRed,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * Compact hold-to-talk button (~48dp) for the mapping dialogs — same press
 * contract as the main PTT FAB: record while held, transcribe on release,
 * ignored entirely while a capture is already being transcribed.
 */
@Composable
private fun MappingMicButton(
    recording: Boolean,
    sending: Boolean,
    onPressed: () -> Unit,
    onReleased: () -> Unit,
) {
    val currentSending by rememberUpdatedState(sending)
    val currentOnPressed by rememberUpdatedState(onPressed)
    val currentOnReleased by rememberUpdatedState(onReleased)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (recording) MonitorColors.PttRecording else MonitorColors.PttIdle)
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (sending) 0.3f else 0.7f),
                shape = CircleShape,
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        if (!currentSending) {
                            currentOnPressed()
                            tryAwaitRelease()
                            currentOnReleased()
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (sending) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp,
            )
        } else {
            MicGlyph(modifier = Modifier.size(22.dp))
        }
    }
}
