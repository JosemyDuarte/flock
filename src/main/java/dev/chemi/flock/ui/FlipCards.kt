package dev.chemi.flock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlinx.serialization.Serializable

/** How a card shows its new digits. */
@Serializable
enum class DigitAnimation { FLIP, SLIDE, FADE, NONE }

/** One card: its [value], shown as [labels]`[value]`, and how long a change takes. */
data class CardValue(val value: Int, val labels: List<String> = TWO_DIGITS, val durationMs: Int)

/**
 * A row of split-flap cards, as large as [modifier] allows. Each card animates its own change.
 * [celebration] runs from 0 to 1 to make the cards hop one after another. When [animation] or the
 * last card's duration changes, the last card replays its latest change so the choice shows at once.
 */
@Composable
fun FlipCards(
    cards: List<CardValue>,
    animation: DigitAnimation,
    color: Color,
    background: Color,
    modifier: Modifier = Modifier,
    celebration: () -> Float = { 1f },
) {
    val states = cards.mapIndexed { i, card -> key(i) { rememberCard(card.value, card.durationMs) } }
    val glowRadius = with(LocalDensity.current) { GLOW_RADIUS_DP.dp.toPx() }
    val painter = remember(glowRadius) { CardPainter(glowRadius) }

    val last = states.last()
    val lastCard = cards.last()
    var previewed by remember { mutableStateOf(animation to lastCard.durationMs) }
    LaunchedEffect(animation, lastCard.durationMs) {
        if (previewed == animation to lastCard.durationMs) return@LaunchedEffect
        previewed = animation to lastCard.durationMs
        val size = lastCard.labels.size
        last.animate((last.to + size - 1) % size, last.to, lastCard.durationMs)
    }

    Canvas(modifier) {
        val count = cards.size
        val cw = min(size.height * HEIGHT_FILL * CARD_ASPECT, size.width * WIDTH_FILL / (count + (count - 1) * GAP))
        val ch = cw / CARD_ASPECT
        val step = cw * (1f + GAP)
        val firstX = size.width / 2f - step * (count - 1) / 2f
        val stagger = celebration() * (1f + STAGGER * (count - 1))
        val argb = color.toArgb()
        val backgroundArgb = background.toArgb()
        drawIntoCanvas { canvas ->
            for (i in 0 until count) {
                val card = states[i]
                val labels = cards[i].labels
                val t = (stagger - i * STAGGER).coerceIn(0f, 1f)
                // Two hops, the second smaller, like a ball settling.
                val bump = abs(sin(2f * PI.toFloat() * t)) * (1f - t)
                canvas.nativeCanvas.withTranslation(firstX + i * step, size.height / 2f - ch * HOP * bump) {
                    scale(1f + SWELL * bump, 1f + SWELL * bump)
                    painter.draw(
                        canvas = this,
                        cw = cw,
                        ch = ch,
                        from = labels[card.from.coerceIn(labels.indices)],
                        to = labels[card.to.coerceIn(labels.indices)],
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

/** "00" to "99". */
val TWO_DIGITS = List(100) { if (it < 10) "0$it" else "$it" }

private const val CARD_ASPECT = 1.16f
private const val HEIGHT_FILL = 0.9f
private const val WIDTH_FILL = 0.94f
private const val GAP = 0.08f
private const val GLOW_RADIUS_DP = 24
private const val STAGGER = 0.15f
private const val HOP = 0.12f
private const val SWELL = 0.06f
private const val GLOW_FLASH = 3f
