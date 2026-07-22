package com.trindev.voicemonitor.ui

import com.trindev.voicemonitor.R

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trindev.voicemonitor.state.VoiceResult
import com.trindev.voicemonitor.ui.theme.MonitorColors
import java.util.Locale

/**
 * Voice control layer floating over the waveform area: last-result overlay panel,
 * Reset button (clears the mock measurement) and the push-to-talk FAB (spec §3.1–§3.4).
 */
@Composable
fun VoiceOverlay(
    recording: Boolean,
    sending: Boolean,
    lastResult: VoiceResult?,
    onPttPressed: () -> Unit,
    onPttReleased: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        if (lastResult != null) {
            ResultOverlayPanel(
                result = lastResult,
                modifier = Modifier.widthIn(max = 380.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ResetButton(
                enabled = !sending && !recording,
                onReset = onReset,
            )
            Spacer(modifier = Modifier.width(20.dp))
            PttFab(
                recording = recording,
                sending = sending,
                onPttPressed = onPttPressed,
                onPttReleased = onPttReleased,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Push-to-talk FAB
// ---------------------------------------------------------------------------

@Composable
private fun PttFab(
    recording: Boolean,
    sending: Boolean,
    onPttPressed: () -> Unit,
    onPttReleased: () -> Unit,
) {
    // Keep the gesture handler stable across recompositions while reading fresh values.
    val currentSending by rememberUpdatedState(sending)
    val currentOnPressed by rememberUpdatedState(onPttPressed)
    val currentOnReleased by rememberUpdatedState(onPttReleased)

    val pulse = rememberInfiniteTransition(label = "pttPulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pttPulseScale",
    )
    val scale = if (recording) pulseScale else 1f
    val fabColor = when {
        recording -> MonitorColors.PttRecording
        sending -> MonitorColors.PttIdle.copy(alpha = 0.5f)
        else -> MonitorColors.PttIdle
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            if (recording) {
                // Soft red halo pulsing behind the FAB while listening.
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .graphicsLayer {
                            scaleX = pulseScale * 1.15f
                            scaleY = pulseScale * 1.15f
                            alpha = 0.35f
                        }
                        .clip(CircleShape)
                        .background(MonitorColors.PttRecording),
                )
            }
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(fabColor)
                    .border(
                        width = 2.dp,
                        color = Color.White.copy(alpha = if (sending) 0.3f else 0.8f),
                        shape = CircleShape,
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                // Press-and-hold: record while held, stop on release
                                // or cancel. Ignored entirely while a request is in
                                // flight (no overlapping recordings, spec §3.1).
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
                        modifier = Modifier.size(34.dp),
                        color = Color.White,
                        strokeWidth = 3.dp,
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        MicGlyph(modifier = Modifier.size(30.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.voice_button_label),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        val statusText = when {
            recording -> stringResource(R.string.voice_hint_recording)
            sending -> stringResource(R.string.voice_hint_sending)
            else -> stringResource(R.string.voice_hint_idle)
        }
        Text(
            text = statusText,
            color = if (recording) MonitorColors.PttRecording else MonitorColors.TextDim,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Hand-drawn mic glyph, shared with the mapping dialogs' hold-to-talk button. */
@Composable
internal fun MicGlyph(
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.08f
        // Capsule body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.36f, h * 0.04f),
            size = Size(w * 0.28f, h * 0.5f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
        )
        // Pickup arc (bottom half of an oval around the capsule)
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.18f),
            size = Size(w * 0.56f, h * 0.52f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        // Stem + base
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.7f),
            end = Offset(w * 0.5f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.34f, h * 0.9f),
            end = Offset(w * 0.66f, h * 0.9f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

// ---------------------------------------------------------------------------
// Reset button — clears the mock measurement back to "---"
// ---------------------------------------------------------------------------

@Composable
private fun ResetButton(
    enabled: Boolean,
    onReset: () -> Unit,
) {
    OutlinedButton(
        onClick = onReset,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = 1.dp,
            color = Color.White.copy(alpha = if (enabled) 0.7f else 0.25f),
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = Color.White,
            disabledContentColor = Color.White.copy(alpha = 0.35f),
        ),
    ) {
        Text(text = "Reset", fontSize = 14.sp)
    }
}

// ---------------------------------------------------------------------------
// Result overlay panel
// ---------------------------------------------------------------------------

@Composable
private fun ResultOverlayPanel(
    result: VoiceResult,
    modifier: Modifier = Modifier,
) {
    val intentColor =
        if (result.intent == "UNKNOWN") MonitorColors.HealthYellow else MonitorColors.HrGreen
    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.72f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = "transcript: \"${result.transcript}\"",
                color = Color.White,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "intent: ${result.intent}",
                color = intentColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row {
                Text(
                    text = "conf: " + String.format(Locale.US, "%.2f", result.confidence),
                    color = Color.White,
                    fontSize = 14.sp,
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = "${result.totalMs} ms",
                    color = MonitorColors.TextDim,
                    fontSize = 14.sp,
                )
            }
        }
    }
}
