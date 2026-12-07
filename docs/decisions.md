# Decisions

Newest first. Each entry says what was decided, what else was weighed, and why.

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
