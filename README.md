# Flock

A full-screen desk display for a phone lying on a desk (`dev.chemi.flock`). It shows one screen at
a time, landscape and immersive, with the screen kept on.

| Gesture | What it does |
| --- | --- |
| Swipe left or right | Next or previous screen |
| Tap | The current screen's settings, beside it. Tap again, press back or ✕ to close |
| Press and hold | **Screens**: reorder and hide screens. Also reachable from **Screens** in any settings panel |

Flock reopens on the screen you left it on. Everything is saved as you change it.

## Screens

### Clock

![Flip clock with a work-day line](docs/screenshots/clock.png)

Split-flap cards for hours, minutes and, if you want, seconds. Digit changes flip, slide, fade or
switch instantly. *Moments* change the clock's color at set times with a little hop, and a line
along the bottom fills through the work day.

### Plane spotter

![Radar of planes around Heathrow, listed by route](docs/screenshots/planes.png)

A radar of the aircraft flying around you, from the adsb.lol live ADS-B feed, with the nearest
listed beside it by route, such as LHR → VIE. Range, refresh, units, labels and planes on the
ground are settings. It follows the phone's approximate location, or a spot you pin. That location
is sent to adsb.lol, and the callsigns around it to adsbdb.com for their routes.

![Details of one flight](docs/screenshots/flight.png)

Tap a flight for its flight number, airline, airports, aircraft and live altitude and speed. Tap
again to go back.

### Pomodoro

![Pomodoro focus session on flip cards](docs/screenshots/pomodoro.png)

Focus sessions and breaks on flip cards, with a long break every few rounds. The timer keeps
running while you look at another screen or close the app, and chimes when a phase ends.

### Timer

![Timer presets](docs/screenshots/timer.png)

A countdown with one-tap presets. It rings when it ends even if Flock is closed or the phone is
locked.

Every screen drifts a few pixels each minute so nothing burns into an OLED panel.

## Build

```sh
source scripts/env.sh
./gradlew assembleDebug testDebugUnitTest ktlintCheck
adb install -r build/outputs/apk/debug/Flock-debug.apk
```

## Adding a screen

```sh
scripts/new-screen.sh weather Weather "Weather"
```

See [AGENTS.md](AGENTS.md) for the screen contract and conventions, and
[docs/decisions.md](docs/decisions.md) for why things are the way they are.
