package dev.chemi.flock.clock

import dev.chemi.flock.ui.DigitAnimation
import dev.chemi.flock.ui.MINUTES_PER_DAY
import kotlinx.serialization.Serializable

const val MIN_ANIMATION_SECONDS = 0.2f
const val MAX_ANIMATION_SECONDS = 1.5f

/** From minute of day [at] until the next moment, the clock shows [color] (ARGB) and [label]. */
@Serializable
data class ColorMoment(val at: Int, val color: Long, val label: String)

/**
 * Everything the user can change. Times are minutes of the day (0..1439). [baseColor] shows from
 * midnight until the first of [moments], which are sorted by [ColorMoment.at] with no two at the
 * same minute.
 */
@Serializable
data class ClockSettings(
    val baseColor: Long = 0xFFD8F6FF,
    val background: Long = 0xFF000000,
    val animation: DigitAnimation = DigitAnimation.FLIP,
    val animationSeconds: Float = 0.6f,
    val workStart: Int = 9 * 60,
    val workEnd: Int = 18 * 60,
    val showSeconds: Boolean = false,
    val moments: List<ColorMoment> = listOf(
        ColorMoment(10 * 60, 0xFF69F0AE, "Morning tea"),
        ColorMoment(12 * 60, 0xFFFFD740, "Lunch"),
        ColorMoment(18 * 60, 0xFFFF5252, "End of work"),
    ),
) {
    init {
        require(animationSeconds in MIN_ANIMATION_SECONDS..MAX_ANIMATION_SECONDS)
        require(workStart in 0 until workEnd && workEnd < MINUTES_PER_DAY)
        require(moments.all { it.at in 0 until MINUTES_PER_DAY })
        require(moments.zipWithNext().all { (a, b) -> a.at < b.at })
    }

    /** Adds [moment], replacing the one at [replacing] if given and any other at the same minute. */
    fun withMoment(moment: ColorMoment, replacing: Int? = null): ClockSettings = copy(
        moments = (moments.filter { it.at != replacing && it.at != moment.at } + moment).sortedBy { it.at },
    )

    fun withoutMoment(at: Int): ClockSettings = copy(moments = moments.filter { it.at != at })
}
