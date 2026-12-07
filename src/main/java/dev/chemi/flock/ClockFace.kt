package dev.chemi.flock

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withTranslation
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The split-flap cards for hours, minutes and, with [showSeconds], seconds, as large as [modifier]
 * allows. Each card animates its own change. [celebration] runs from 0 to 1 when a color moment
 * starts, and the cards hop one after another.
 */
@Composable
fun ClockFace(
    time: LocalTime,
    is24Hour: Boolean,
    animation: DigitAnimation,
    animationSeconds: Float,
    showSeconds: Boolean,
    color: Color,
    background: Color,
    celebration: () -> Float,
    modifier: Modifier = Modifier,
) {
    val durationMs = if (animation == DigitAnimation.NONE) 0 else (animationSeconds * 1000f).roundToInt()
    val hours = rememberCard(if (is24Hour) time.hour else (time.hour + 11) % 12 + 1, durationMs)
    val minutes = rememberCard(time.minute, durationMs)
    // A seconds change must settle before the next tick, and costs nothing while the card is hidden.
    val seconds = rememberCard(time.second, if (showSeconds) min(durationMs, MAX_SECONDS_FLIP_MS) else 0)
    val glowRadius = with(LocalDensity.current) { GLOW_RADIUS_DP.dp.toPx() }
    val painter = remember(glowRadius) { CardPainter(glowRadius) }
    val hourLabels = if (is24Hour) TWO_DIGITS else PLAIN_DIGITS

    // Replays the minute's last change when the animation settings change, so the choice shows at once.
    var previewed by remember { mutableStateOf(animation to durationMs) }
    LaunchedEffect(animation, durationMs) {
        if (previewed == animation to durationMs) return@LaunchedEffect
        previewed = animation to durationMs
        minutes.animate((minutes.to + 59) % 60, minutes.to, durationMs)
    }

    Canvas(modifier) {
        val count = if (showSeconds) 3 else 2
        val cw = min(size.height * HEIGHT_FILL * CARD_ASPECT, size.width * WIDTH_FILL / (count + (count - 1) * GAP))
        val ch = cw / CARD_ASPECT
        val step = cw * (1f + GAP)
        val firstX = size.width / 2f - step * (count - 1) / 2f
        val stagger = celebration() * (1f + STAGGER * (count - 1))
        val argb = color.toArgb()
        val backgroundArgb = background.toArgb()
        drawIntoCanvas { canvas ->
            for (i in 0 until count) {
                val card = when (i) {
                    0 -> hours
                    1 -> minutes
                    else -> seconds
                }
                val labels = if (i == 0) hourLabels else TWO_DIGITS
                val t = (stagger - i * STAGGER).coerceIn(0f, 1f)
                // Two hops, the second smaller, like a ball settling.
                val bump = abs(sin(2f * PI.toFloat() * t)) * (1f - t)
                canvas.nativeCanvas.withTranslation(firstX + i * step, size.height / 2f - ch * HOP * bump) {
                    scale(1f + SWELL * bump, 1f + SWELL * bump)
                    painter.draw(
                        canvas = this,
                        cw = cw,
                        ch = ch,
                        from = labels[card.from],
                        to = labels[card.to],
                        progress = card.progress.value,
                        animation = animation,
                        color = argb,
                        background = backgroundArgb,
                        glowBoost = 1f + GLOW_FLASH * bump,
                    )
                }
            }
        }
    }
}

/** One card's value: a change runs [progress] from 0 to 1 while it turns [from] into [to]. */
@Stable
private class Card(value: Int) {
    var from by mutableIntStateOf(value)
    var to by mutableIntStateOf(value)
    val progress = Animatable(1f)

    suspend fun animate(from: Int, to: Int, durationMs: Int) {
        this.from = from
        this.to = to
        if (durationMs == 0) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMs, easing = LinearEasing))
        }
    }
}

@Composable
private fun rememberCard(value: Int, durationMs: Int): Card {
    val card = remember { Card(value) }
    val duration by rememberUpdatedState(durationMs)
    LaunchedEffect(value) {
        if (value != card.to) card.animate(card.to, value, duration)
    }
    return card
}

private val TWO_DIGITS = Array(60) { if (it < 10) "0$it" else "$it" }

// Covers 0..23 so a switch from 24 h mid-flip still has a label for the old hour.
private val PLAIN_DIGITS = Array(24) { "$it" }

private const val CARD_ASPECT = 1.16f
private const val HEIGHT_FILL = 0.9f
private const val WIDTH_FILL = 0.94f
private const val GAP = 0.08f
private const val GLOW_RADIUS_DP = 24
private const val MAX_SECONDS_FLIP_MS = 800
private const val STAGGER = 0.15f
private const val HOP = 0.12f
private const val SWELL = 0.06f
private const val GLOW_FLASH = 3f
