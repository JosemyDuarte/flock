package dev.chemi.flock.clock

/** The moment whose color shows at [minuteOfDay], or null before the day's first moment. */
fun activeMoment(settings: ClockSettings, minuteOfDay: Int): ColorMoment? =
    settings.moments.lastOrNull { it.at <= minuteOfDay }

enum class WorkPhase { BEFORE, DURING, AFTER }

/**
 * Where the day stands against the work slot. [elapsedFraction] is how much of the slot has
 * passed (0 before it, 1 after it). [remainingMinutes] counts down to the slot's start while
 * BEFORE and to its end while DURING, rounded up so it never reads 0 early; it is 0 AFTER.
 */
data class WorkProgress(val phase: WorkPhase, val elapsedFraction: Float, val remainingMinutes: Int)

/** [start] and [end] are minutes of the day with start < end; [secondOfDay] is the time now. */
fun workProgress(start: Int, end: Int, secondOfDay: Int): WorkProgress {
    val startSecond = start * 60
    val endSecond = end * 60
    return when {
        secondOfDay < startSecond -> WorkProgress(WorkPhase.BEFORE, 0f, ceilMinutes(startSecond - secondOfDay))

        secondOfDay < endSecond -> WorkProgress(
            WorkPhase.DURING,
            (secondOfDay - startSecond).toFloat() / (endSecond - startSecond),
            ceilMinutes(endSecond - secondOfDay),
        )

        else -> WorkProgress(WorkPhase.AFTER, 1f, 0)
    }
}

/** The text beside the work line, e.g. "3 h 20 min left". */
fun workText(progress: WorkProgress): String = when (progress.phase) {
    WorkPhase.BEFORE -> "Starts in ${duration(progress.remainingMinutes)}"
    WorkPhase.DURING -> "${duration(progress.remainingMinutes)} left"
    WorkPhase.AFTER -> "Done for today"
}

private fun duration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

private fun ceilMinutes(seconds: Int): Int = (seconds + 59) / 60
