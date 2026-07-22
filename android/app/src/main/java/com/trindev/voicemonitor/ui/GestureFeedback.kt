package com.trindev.voicemonitor.ui

import android.view.ViewConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.trindev.voicemonitor.commands.Gesture
import com.trindev.voicemonitor.ui.theme.MonitorColors
import kotlinx.coroutines.delay

/** One fired gesture injection to visualize; [nonce] retriggers repeats at the same spot. */
data class FingerFeedback(
    val xPct: Float,
    val yPct: Float,
    val gesture: String,
    val nonce: Long,
)

/** Ring expansion time; long presses keep their pulsing dot beyond this. */
private const val RING_MS = 600

/** Extra hold beyond the system long-press timeout (must match MainActivity). */
private const val LONG_PRESS_MARGIN_MS = 150L

/**
 * The "voice finger": a brief expanding accent ring at the injection point so
 * the audience SEES where the synthetic touch landed. LONG_PRESS additionally
 * keeps a pulsing filled dot for the whole press duration. The overlay draws
 * only — no pointer input — so the injected MotionEvents pass right through it.
 */
@Composable
fun GestureFeedbackOverlay(
    feedback: FingerFeedback?,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (feedback == null) return
    val gesture = Gesture.fromId(feedback.gesture)
    val holdMs = remember { ViewConfiguration.getLongPressTimeout() + LONG_PRESS_MARGIN_MS }
    val currentOnFinished by rememberUpdatedState(onFinished)

    val ring = remember(feedback.nonce) { Animatable(0f) }
    LaunchedEffect(feedback.nonce) {
        ring.snapTo(0f)
        ring.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = RING_MS, easing = FastOutSlowInEasing),
        )
        if (gesture == Gesture.LONG_PRESS) {
            // Keep the dot up until the injected finger lifts.
            delay((holdMs - RING_MS).coerceAtLeast(0L))
        }
        currentOnFinished()
    }

    val pulse = rememberInfiniteTransition(label = "fingerPulse")
    val dotScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 280),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "fingerDotScale",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val center = Offset(feedback.xPct * size.width, feedback.yPct * size.height)
        val t = ring.value
        if (t < 1f) {
            drawCircle(
                color = MonitorColors.MappingAccent.copy(alpha = 1f - t),
                radius = 10.dp.toPx() + t * 38.dp.toPx(),
                center = center,
                style = Stroke(width = 3.dp.toPx()),
            )
        }
        if (gesture == Gesture.LONG_PRESS) {
            drawCircle(
                color = MonitorColors.MappingAccent.copy(alpha = 0.7f),
                radius = 9.dp.toPx() * dotScale,
                center = center,
            )
        }
    }
}
