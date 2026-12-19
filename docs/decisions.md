# Decisions

Newest first. Each entry says what was decided, what else was weighed, and why.

## 2026-12-07: The Pomodoro chimes from an exact alarm, on the wall clock

**Decision.** `reconcilePomodoro` (`pomodoro/PomodoroAlarm.kt`) sets an exact `RTC_WAKEUP` alarm
at the end of the running phase, and `PomodoroReceiver` chimes when it fires. It is the only source
of the chime. `FlockApplication` calls it on start and after every write of the Pomodoro, and the
receiver calls it after chiming so a chained phase (auto start) gets its alarm.

**Considered.** *Chiming from the composable*, as before. Rejected: a phase that ended with the page
swiped away, the app in the background or killed, or the phone rebooted was silent.

**Why.** The alarm wakes the app wherever it is, so the chime rings in all of those cases and once
on screen. The Pomodoro stores epoch milliseconds, so its alarm stays on the wall clock and follows
the same clock its times do; it has no `rebase` like the timer. Lateness is measured from the
receiver's log line, `chime wall=… end=…` under the tag `flock.pomodoro`.

**Measured** on a Galaxy S22, Android 16, with 1-minute phases and auto start: one chime with the
page in front (22 ms late), one with the app killed (392 ms), and one for the first phase ending
after a reboot (354 ms, the alarm starting the app cold). A phase that ended during the reboot was
silent: Samsung delivered `BOOT_COMPLETED` to Flock 26 s after boot finished, past the receiver's
5 s window. That window is deliberate, so a chime never sounds long after its phase ended.

**The page never writes the settled timer.** If it stored the next phase when one ended, that
write would reach `reconcilePomodoro` before the alarm fired, cancel or move the alarm, and the
chime would never ring with the page on screen. The stored timer changes only on a tap or a settings
change, and a settings change settles first (`withConfig`) so a new length applies from the next
phase.

## 2026-12-07: The timer's alarm is `setExactAndAllowWhileIdle` on elapsed time, not `setAlarmClock`

**Decision.** `scheduleAlarm` (`timer/TimerSystem.kt`) wakes the receiver with
`setExactAndAllowWhileIdle(ELAPSED_REALTIME_WAKEUP, …)`. The app holds `USE_EXACT_ALARM`, which
Android 13+ grants on install (sideloaded, so Play's policy for it does not apply).

**Measured** on a Galaxy S22, Android 16, with `scripts/timer-device-check.sh`. Lateness is the time
from the timer's end to `RingService` starting:

| Scenario | `setAlarmClock` | `setExactAndAllowWhileIdle` |
| --- | --- | --- |
| Page in front | 79 ms | |
| Page swiped away | 43 ms, 76 ms | |
| App in background | 136 ms | |
| Process killed | 428 ms | 429 ms |
| Deep Doze | phone refused to enter deep idle | 160 ms, still idle when it rang |
| Clock set 1 h ahead mid-run | 71 ms | 75 ms |
| Reboot mid-run | 517 ms | 462 ms |

**Why.** Both ring in every case. `setAlarmClock` also sets the phone's "next alarm" to the timer's
end (lock screen, status bar, other apps' alarm widgets) and keeps the phone out of Doze for the
whole run. It is also set by wall time, so a clock change needs a reschedule. The elapsed alarm has
none of those costs. Switch back only if a phone shows the elapsed alarm deferred in Doze.

## 2026-12-07: The timer rings through one idempotent `reconcile`

**Decision.** The timer stores only `Reset`, `Running` (its end on both clocks, with the boot
count) or `Paused` (`timer/Timer.kt`). Ringing and missed are not stored; `at(now)` derives them
from `Running` and the time. One function, `reconcile` (`timer/TimerSystem.kt`), reads the stored
timer and makes the exact alarm, the notifications and `RingService` match it. Writers (the
screen, notification buttons) only write the timer; a SharedPreferences listener in
`FlockApplication` then calls `reconcile`. The alarm, boot, app update, clock change and the exact
alarm permission broadcast call it directly.

**Considered.**

- *Storing ringing and missed.* Rejected. Something would have to write them at the moment the
  timer ends, which is exactly when no Flock code may be running, and two copies of "has it ended"
  drift apart.
- *Scheduling from each button handler.* Rejected. Every path (screen, notification, boot) would
  have to know every side effect, and a reboot or an app update would lose the alarm.

**Why.** `reconcile` keeps nothing and applies the difference, so any trigger, any number of times,
in any order, ends in the same place.

**Do not remove the 1 s tolerance in `rebase`.** `reconcile` writes a rebased timer, and that write
calls `reconcile` again. Two clocks are never read at the same instant, so without the tolerance
every pass would re-anchor by a few milliseconds, write, and loop forever.

**`dismiss` is not `reset`.** `dismiss` only clears a ringing or missed timer, so a Dismiss tapped
on a stale notification cannot cancel a timer that was restarted meanwhile. Cancel uses `reset`.

## 2026-12-07: Long press opens the app settings, not a three-finger gesture

**Decision.** A long press anywhere opens the app settings (screen order and visibility). Each
screen's settings panel also has a **Screens** button in its header that opens the same panel.

**Considered.**

- *Three-finger tap*, the first idea. Rejected. Several Android skins (Samsung, Xiaomi, OnePlus,
  Oppo) take three-finger swipes for screenshots or split screen, so the gesture fires the system
  action instead. It is also hard to do on a phone lying on a desk, and nobody finds it without
  being told.
- *A settings page at the end of the swipe.* Rejected. It is a page you land on by accident and
  then swipe past every lap.
- *A floating button.* Rejected. Anything always on screen burns into an OLED panel and spoils
  the full-screen look.

**Why long press.** It needs one finger, works with the phone flat on a desk, and does not clash
with tap (screen settings) or swipe (next screen). The **Screens** button is the visible way in,
so the gesture is a shortcut and not the only door.

## 2026-12-07: One `Screen` contract, one registry, state per screen

**Decision.** Every page implements `Screen<S>` (`Screen.kt`) and is listed once in `SCREENS`
(`Screens.kt`). `S` is a `@Serializable` class holding all the screen keeps across restarts,
stored as JSON under `screen.<id>`. App-wide settings (`AppSettings`) hold only screen ids.

**Why.** Adding a screen touches its own package plus one line. Screens cannot read each other's
state, so a broken screen cannot break another. Order and visibility are computed from ids, so a
newly registered screen shows up after the user's chosen order without a migration.

**Consequence.** A page leaves composition when swiped away. Anything that must keep running while
it is off screen lives in `S` as data the page can catch up from, like the Pomodoro's `endsAt`
timestamp, never in a coroutine or `remember`.

## 2026-12-07: adsb.lol for plane data

**Decision.** The plane spotter polls `https://api.adsb.lol/v2/point/{lat}/{lon}/{radius_nm}`.

**Considered.** OpenSky Network allows 400 anonymous requests a day, which a 10 s refresh uses up
in about an hour. airplanes.live answered 403 to a plain request during testing.
adsb.lol needs no key, has no daily cap, and returns each aircraft's distance and bearing from the
query point, which places it on the radar directly.

**Privacy.** The radar's center is sent to adsb.lol. The settings panel says so.

## 2026-12-08: adsbdb for flight routes

**Decision.** The plane spotter names each flight by its route ("LHR → HER"), looked up per
callsign at `https://api.adsbdb.com/v0/callsign/{callsign}`. Tapping a flight asks
`/v0/aircraft/{hex}?callsign=...` for the airframe too. Routes are kept for the whole process, so
each callsign is asked about once.

**Considered.** adsb.lol's `POST /api/0/routeset` answered 201 with an empty body for every
request during testing. adsb.im's own routeset refuses clients without prior approval.

**Privacy.** adsbdb sees the callsigns of the planes near the radar's center, which hints at where
the phone is.

## 2026-12-08: Gradle 9, AGP 9 and JDK 21

**Decision.** Gradle 9.9.3, AGP 9.5.3, Kotlin 2.5.0, and Java and Kotlin compiled for JDK 21, the
JDK in `.toolchain/`. AGP 9 compiles Kotlin itself, so the `org.jetbrains.kotlin.android` plugin
is gone; applying it again fails the build.

**Considered.** JDK 25, the newest LTS, would mean replacing the toolchain JDK for no gain on
Android, where D8 turns the bytecode into dex anyway. The old `jvmToolchain(17)` needed a JDK 17
that `.toolchain/` does not have.

## 2026-12-18: The mascot feels the phone as an overlay, never as a mood

**Decision.** The phone's accelerometer, light and proximity sensors drive `Shape.feeling(body)`,
laid over the mood's shape after `look`. They never change the `Mood`, which stays a reading of
the office's air and temperature from Home Assistant. A tilt leans the jelly body downhill, a jolt
or the lights going out startles it, the lights coming on dazzle it, a hand over the screen greets
it, and a dark room dims it until it falls asleep after 45 s. A body that has felt nothing leaves
the shape unchanged, so the mood goldens hold.

**Considered.** Making darkness a mood would let a dark room hide a real problem, such as Gasping
air, behind Drowsy or Lost. Taps stay with the shell: a poke reaction would steal the tap that
opens the settings.
