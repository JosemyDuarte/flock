package dev.chemi.flock.timer

import dev.chemi.flock.decode
import dev.chemi.flock.encode
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerTest {

    private val min = 60_000L
    private val t0 = Moment(elapsed = 3_600_000, wall = 1_765_000_000_000, boot = 7)
    private val fiveMinutes = TimerState().start(seconds = 300, now = t0)

    @Test
    fun `start counts down the preset from now`() {
        assertEquals(TimerView.Running(remainingMs = 5 * min, totalMs = 5 * min), fiveMinutes.at(t0))
        assertEquals(TimerView.Running(remainingMs = 3 * min, totalMs = 5 * min), fiveMinutes.at(t0 + 2 * min))
    }

    @Test
    fun `the end rings for the ring window, then counts as missed`() {
        val end = t0 + 5 * min
        assertEquals(TimerView.Running(1, 5 * min), fiveMinutes.at(end + -1))
        assertEquals(TimerView.Ringing(overMs = 0), fiveMinutes.at(end))
        assertEquals(TimerView.Ringing(overMs = 5 * min - 1), fiveMinutes.at(end + (5 * min - 1)))
        assertEquals(TimerView.Missed(overMs = 5 * min), fiveMinutes.at(end + 5 * min))
        assertEquals(TimerView.Missed(overMs = 600 * min), fiveMinutes.at(end + 600 * min))
    }

    @Test
    fun `the ring window follows the setting`() {
        val oneMinuteRing = fiveMinutes.copy(config = TimerConfig(ringMinutes = 1))
        assertEquals(TimerView.Missed(overMs = min), oneMinuteRing.at(t0 + 6 * min))
    }

    @Test
    fun `pausing keeps what is left however long it waits, and resuming counts on from it`() {
        val paused = fiveMinutes.toggle(now = t0 + min)
        assertEquals(TimerView.Paused(remainingMs = 4 * min, totalMs = 5 * min), paused.at(t0 + 900 * min))
        val resumed = paused.toggle(now = t0 + 60 * min)
        assertEquals(TimerView.Running(remainingMs = 4 * min, totalMs = 5 * min), resumed.at(t0 + 60 * min))
        assertEquals(TimerView.Ringing(overMs = 0), resumed.at(t0 + 64 * min))
    }

    @Test
    fun `toggle resets an ended timer and leaves a reset one alone`() {
        assertEquals(Countdown.Reset, fiveMinutes.toggle(now = t0 + 5 * min).countdown)
        assertEquals(Countdown.Reset, fiveMinutes.toggle(now = t0 + 50 * min).countdown)
        assertEquals(TimerState(), TimerState().toggle(now = t0))
    }

    @Test
    fun `a minute more lengthens a running or paused timer`() {
        val running = fiveMinutes.addMinute(now = t0 + 2 * min)
        assertEquals(TimerView.Running(remainingMs = 4 * min, totalMs = 6 * min), running.at(t0 + 2 * min))
        val paused = fiveMinutes.toggle(now = t0 + 2 * min).addMinute(now = t0 + 9 * min)
        assertEquals(TimerView.Paused(remainingMs = 4 * min, totalMs = 6 * min), paused.at(t0 + 9 * min))
    }

    @Test
    fun `a minute more restarts an ended timer with one minute, and starts one from reset`() {
        val oneMinute = TimerView.Running(remainingMs = min, totalMs = min)
        val ringing = t0 + 6 * min
        assertEquals(oneMinute, fiveMinutes.addMinute(now = ringing).at(ringing))
        val missed = t0 + 60 * min
        assertEquals(oneMinute, fiveMinutes.addMinute(now = missed).at(missed))
        assertEquals(oneMinute, TimerState().addMinute(now = t0).at(t0))
    }

    @Test
    fun `a minute more stops at 99 59 left`() {
        val almostFull = TimerState().start(seconds = MAX_SECONDS - 30, now = t0)
        assertEquals(TimerView.Running(remainingMs = MAX_MS, totalMs = MAX_MS), almostFull.addMinute(t0).at(t0))
        assertEquals(
            TimerView.Running(remainingMs = MAX_MS, totalMs = MAX_MS),
            almostFull.addMinute(t0).addMinute(t0).at(t0),
        )
    }

    @Test
    fun `dismiss silences an ended timer and leaves a counting one alone`() {
        assertEquals(TimerState(), fiveMinutes.dismiss(now = t0 + 6 * min))
        assertEquals(TimerState(), fiveMinutes.dismiss(now = t0 + 60 * min))
        assertEquals(fiveMinutes, fiveMinutes.dismiss(now = t0 + min))
        val paused = fiveMinutes.toggle(now = t0 + min)
        assertEquals(paused, paused.dismiss(now = t0 + 60 * min))
    }

    @Test
    fun `reset stops any timer and keeps the settings`() {
        val config = TimerConfig(presetsSeconds = listOf(90), ringMinutes = 2, color = 0xFFFFFFFF)
        val running = TimerState(config).start(seconds = 90, now = t0)
        assertEquals(TimerState(config), running.reset())
        assertEquals(TimerState(config), running.toggle(now = t0).reset())
        assertEquals(TimerState(config), running.reset().reset())
    }

    @Test
    fun `after a reboot the time left comes from the wall clock`() {
        val tenMinutes = TimerState().start(seconds = 600, now = t0)
        // Four minutes later the phone has rebooted: elapsed time starts over and the boot count grows.
        val rebooted = Moment(elapsed = 5_000, wall = t0.wall + 4 * min, boot = t0.boot + 1)
        assertEquals(TimerView.Running(remainingMs = 6 * min, totalMs = 10 * min), tenMinutes.at(rebooted))
        val longAfter = Moment(elapsed = 5_000, wall = t0.wall + 11 * min, boot = t0.boot + 1)
        assertEquals(TimerView.Ringing(overMs = min), tenMinutes.at(longAfter))
    }

    @Test
    fun `within one boot a wall clock change does not move the end`() {
        val clockSetAnHourAhead = Moment(t0.elapsed + 2 * min, t0.wall + 62 * min, t0.boot)
        assertEquals(TimerView.Running(3 * min, 5 * min), fiveMinutes.at(clockSetAnHourAhead))
    }

    @Test
    fun `a wall clock set back while the phone was off never shows more than the length`() {
        val setBack = Moment(elapsed = 5_000, wall = t0.wall - 60 * min, boot = t0.boot + 1)
        assertEquals(TimerView.Running(remainingMs = 5 * min, totalMs = 5 * min), fiveMinutes.at(setBack))
    }

    @Test
    fun `rebase ignores clock disagreement up to a second`() {
        val drifted = Moment(t0.elapsed + min, t0.wall + min + REBASE_TOLERANCE_MS, t0.boot)
        assertSame(fiveMinutes, fiveMinutes.rebase(drifted))
        val back = Moment(t0.elapsed + min, t0.wall + min - REBASE_TOLERANCE_MS, t0.boot)
        assertSame(fiveMinutes, fiveMinutes.rebase(back))
    }

    @Test
    fun `rebase follows a wall clock jump of more than a second, and then settles`() {
        val jumped = Moment(t0.elapsed + min, t0.wall + min + REBASE_TOLERANCE_MS + 1, t0.boot)
        val rebased = fiveMinutes.rebase(jumped)
        assertNotSame(fiveMinutes, rebased)
        assertEquals(Countdown.Running(5 * min, jumped + 4 * min), rebased.countdown)
        assertEquals(fiveMinutes.at(jumped), rebased.at(jumped))
        assertSame(rebased, rebased.rebase(jumped))
        assertSame(rebased, rebased.rebase(jumped + 30 * 1000))
    }

    @Test
    fun `rebase moves a timer onto the new boot, keeping what it shows`() {
        val rebooted = Moment(elapsed = 5_000, wall = t0.wall + 2 * min, boot = t0.boot + 1)
        val rebased = fiveMinutes.rebase(rebooted)
        assertEquals(
            Countdown.Running(5 * min, Moment(5_000 + 3 * min, t0.wall + 5 * min, t0.boot + 1)),
            rebased.countdown,
        )
        assertEquals(fiveMinutes.at(rebooted), rebased.at(rebooted))
        assertSame(rebased, rebased.rebase(rebooted + 10_000))
    }

    @Test
    fun `rebase leaves anything but a running timer alone`() {
        val paused = fiveMinutes.toggle(now = t0)
        val rebooted = Moment(elapsed = 5_000, wall = t0.wall + 2 * min, boot = t0.boot + 1)
        assertSame(paused, paused.rebase(rebooted))
        val reset = TimerState()
        assertSame(reset, reset.rebase(rebooted))
    }

    @Test
    fun `the cue turns amber in the last minute and red in the last ten seconds and at the end`() {
        assertEquals(Cue.CALM, TimerView.Running(60_001, 5 * min).cue())
        assertEquals(Cue.WRAP_UP, TimerView.Running(60_000, 5 * min).cue())
        assertEquals(Cue.WRAP_UP, TimerView.Running(10_001, 5 * min).cue())
        assertEquals(Cue.URGENT, TimerView.Running(10_000, 5 * min).cue())
        assertEquals(Cue.WRAP_UP, TimerView.Paused(30_000, 5 * min).cue())
        assertEquals(Cue.URGENT, TimerView.Ringing(0).cue())
        assertEquals(Cue.URGENT, TimerView.Missed(5 * min).cue())
        assertEquals(Cue.CALM, TimerView.Reset.cue())
    }

    @Test
    fun `the last ten seconds and the ringing pulse, a pause or a miss does not`() {
        assertTrue(TimerView.Running(10_000, 5 * min).pulses())
        assertEquals(false, TimerView.Running(10_001, 5 * min).pulses())
        assertEquals(false, TimerView.Paused(5_000, 5 * min).pulses())
        assertTrue(TimerView.Ringing(3_000).pulses())
        assertEquals(false, TimerView.Missed(5 * min).pulses())
    }

    @Test
    fun `digits round what is left up and the time over down`() {
        assertEquals(300, TimerView.Running(300_000, 5 * min).shownSeconds())
        assertEquals(300, TimerView.Running(299_001, 5 * min).shownSeconds())
        assertEquals(1, TimerView.Running(1, 5 * min).shownSeconds())
        assertEquals(0, TimerView.Ringing(999).shownSeconds())
        assertEquals(61, TimerView.Ringing(61_500).shownSeconds())
        assertEquals(MAX_SECONDS, TimerView.Missed(600 * min).shownSeconds())
    }

    @Test
    fun `the screen wakes when the shown second turns`() {
        assertEquals(1L, TimerView.Running(299_001, 5 * min).msUntilNextSecond())
        assertEquals(1000L, TimerView.Running(300_000, 5 * min).msUntilNextSecond())
        assertEquals(750L, TimerView.Ringing(250).msUntilNextSecond())
        assertNull(TimerView.Paused(250, 5 * min).msUntilNextSecond())
        assertNull(TimerView.Reset.msUntilNextSecond())
    }

    @Test
    fun `presets read as minutes, or minutes and seconds`() {
        assertEquals("1 min", presetLabel(60))
        assertEquals("25 min", presetLabel(1500))
        assertEquals("1:30", presetLabel(90))
        assertEquals("0:05", presetLabel(5))
    }

    @Test
    fun `an invalid stored timer loads as the defaults`() {
        val valid = encode(TimerState(), TimerState.serializer())
        val presets = Regex("\"presetsSeconds\":\\[[^\\]]*\\]")
        val invalid = listOf(
            valid.replace(presets, "\"presetsSeconds\":[]"),
            valid.replace(presets, "\"presetsSeconds\":[60,60,60,60,60,60,60]"),
            valid.replace(presets, "\"presetsSeconds\":[4]"),
            valid.replace(presets, "\"presetsSeconds\":[6000]"),
            valid.replace("\"ringMinutes\":5", "\"ringMinutes\":0"),
            valid.replace("\"ringMinutes\":5", "\"ringMinutes\":31"),
            encode(
                fiveMinutes.toggle(t0),
                TimerState.serializer(),
            ).replace("\"remainingMs\":300000", "\"remainingMs\":300001"),
        )
        for (raw in invalid) {
            assertTrue(raw, raw != valid)
            assertEquals(raw, TimerState(), decode(raw, TimerState.serializer(), TimerState()))
        }
        val custom = TimerState(TimerConfig(presetsSeconds = listOf(5, MAX_SECONDS), ringMinutes = 30))
        assertEquals(custom, decode(encode(custom, TimerState.serializer()), TimerState.serializer(), TimerState()))
    }

    @Test
    fun `running and paused timers survive a save and load`() {
        for (state in listOf(fiveMinutes, fiveMinutes.toggle(t0 + min), TimerState())) {
            assertEquals(state, decode(encode(state, TimerState.serializer()), TimerState.serializer(), TimerState()))
        }
    }

    @Test
    fun `random event sequences keep the timer's invariants`() {
        val random = Random(20261207)
        repeat(300) {
            var now = Moment(random.nextLong(0, 10 * min), 1_765_000_000_000 + random.nextLong(0, 1_000 * min), 1)
            var state = TimerState(TimerConfig(ringMinutes = random.nextInt(1, 4)))
            repeat(200) {
                val before = state.at(now)
                val stateBefore = state
                var rebooted = false
                val event = random.nextInt(7)
                when (event) {
                    START -> state = state.start(random.nextInt(5, 600), now)

                    TOGGLE -> state = state.toggle(now)

                    ADD_MINUTE -> state = state.addMinute(now)

                    DISMISS -> state = state.dismiss(now)

                    RESET -> state = state.reset()

                    WAIT -> now += random.nextLong(0, 3 * min)

                    else -> {
                        now = Moment(random.nextLong(0, min), now.wall + random.nextLong(0, 10 * min), now.boot + 1)
                        rebooted = true
                    }
                }
                val after = state.at(now)
                val context = "event $event: $before -> $after"

                // What reconcile does after every write: a fixed point unless the phone rebooted.
                val rebased = state.rebase(now)
                assertEquals(context, after, rebased.at(now))
                if (!rebooted) assertSame(context, state, rebased)
                state = rebased

                val leftBefore = before.remainingOrNull()
                val leftAfter = after.remainingOrNull()
                if (leftBefore != null && leftAfter != null && event != START && event != ADD_MINUTE) {
                    assertTrue(context, leftAfter <= leftBefore)
                }
                when (after) {
                    is TimerView.Running -> assertTrue(context, after.remainingMs in 1..after.totalMs)
                    is TimerView.Paused -> assertTrue(context, after.remainingMs in 1..after.totalMs)
                    else -> Unit
                }
                if (event == WAIT && before is TimerView.Missed) assertTrue(context, after is TimerView.Missed)
                if (event == DISMISS) {
                    val ended = before is TimerView.Ringing || before is TimerView.Missed
                    if (ended) {
                        assertEquals(
                            context,
                            TimerView.Reset,
                            after,
                        )
                    } else {
                        assertEquals(context, stateBefore, state)
                    }
                }
                if (event == RESET) assertEquals(context, TimerView.Reset, after)
                assertEquals(
                    context,
                    state,
                    decode(encode(state, TimerState.serializer()), TimerState.serializer(), TimerState()),
                )
            }
        }
    }

    private fun TimerView.remainingOrNull(): Long? = when (this) {
        is TimerView.Running -> remainingMs
        is TimerView.Paused -> remainingMs
        else -> null
    }

    private companion object {
        const val START = 0
        const val TOGGLE = 1
        const val ADD_MINUTE = 2
        const val DISMISS = 3
        const val RESET = 4
        const val WAIT = 5
    }
}
