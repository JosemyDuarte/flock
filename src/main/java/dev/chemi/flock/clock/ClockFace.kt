package dev.chemi.flock.clock

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.chemi.flock.ui.CardValue
import dev.chemi.flock.ui.DigitAnimation
import dev.chemi.flock.ui.FlipCards
import java.time.LocalTime
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The cards for hours, minutes and, with [showSeconds], seconds. [celebration] runs from 0 to 1
 * when a color moment starts, and the cards hop one after another.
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
    val hour = if (is24Hour) time.hour else (time.hour + 11) % 12 + 1
    val cards = listOfNotNull(
        CardValue(hour, if (is24Hour) TWO_DIGIT_HOURS else PLAIN_HOURS, durationMs),
        CardValue(time.minute, durationMs = durationMs),
        // A seconds change must settle before the next tick.
        if (showSeconds) CardValue(time.second, durationMs = min(durationMs, MAX_SECONDS_FLIP_MS)) else null,
    )
    FlipCards(cards, animation, color, background, modifier, celebration)
}

private val TWO_DIGIT_HOURS = List(24) { if (it < 10) "0$it" else "$it" }

// Covers 0..23 so a switch from 24 h mid-flip still has a label for the old hour.
private val PLAIN_HOURS = List(24) { "$it" }

private const val MAX_SECONDS_FLIP_MS = 800
