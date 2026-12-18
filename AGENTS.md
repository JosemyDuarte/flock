# Working on Flock

Flock is a landscape Android app (Kotlin, Jetpack Compose) for a phone left on a desk. It is a
row of full-screen **screens**: swipe to move between them, tap for the current screen's settings,
long-press for the app settings (order, hidden screens). Read `docs/decisions.md` before changing
any of that.

## Build and check

```sh
source scripts/env.sh   # JDK and Android SDK from .toolchain/
./gradlew assembleDebug testDebugUnitTest ktlintCheck
adb install -r build/outputs/apk/debug/Flock-debug.apk
```

All three tasks must pass before a commit. `./gradlew ktlintFormat` fixes most style errors.

Screenshot tests (Roborazzi on Robolectric) compare against the goldens in `src/test/screenshots/`
on every `testDebugUnitTest`. After a deliberate visual change, re-record and look at the diff:

```sh
./gradlew recordRoborazziDebug
java scripts/ContactSheet.java docs/screenshots/mascot-moods.png 0.25 4 \
  src/test/screenshots/dev.chemi.flock.mascot.MascotScreenshotTest.{content,stuffy,drowsy,gasping,cold,hot,confused,lost}.png
```

## Layout

```
src/main/java/dev/chemi/flock/
  Screen.kt            The Screen<S> contract every page implements
  Screens.kt           SCREENS: the registry, in default order
  Shell.kt             Pager, tap / long-press handling, side panel, page dots
  AppSettings.kt       Order and visibility as pure functions over screen ids
  AppSettingsPanel.kt  The "Screens" panel
  Stored.kt            A value as Compose state, saved as JSON in SharedPreferences
  MainActivity.kt      Full screen, keep awake, loads every screen's state
  FlockApplication.kt  Process start: timer channels, and reconcile on every timer write
  ui/                  Shared pieces: theme, panel rows, flip cards, pickers, burn-in drift
  clock/               Flip clock with color moments and the work-day line
  planes/              Plane spotter radar (adsb.lol)
  pomodoro/            Pomodoro timer
  timer/               Countdown timer that rings off screen: alarm, receiver, ring service
```

## Adding a screen

```sh
scripts/new-screen.sh <id> <ClassPrefix> "<Title>"     # e.g. weather Weather "Weather"
```

This writes `<id>/<ClassPrefix>Screen.kt`, a working screen with one setting, and appends it to
`SCREENS`. Then:

1. **Model the state first.** Put everything the screen must remember in its `@Serializable`
   state class: settings and long-lived runtime state alike. Give every field a default. Enforce
   invariants with `require` in `init`; a stored value that fails them loads as the defaults.
2. **Content** fills the whole page and paints its own background. Put `Modifier.burnInDrift()`
   on the foreground, after `.background(...)`, so the content drifts and the edges stay covered.
   Use `rememberNow()` for wall-clock time.
3. **Taps.** A tap that no child consumes opens the settings, so only add buttons the screen truly
   needs (the Pomodoro's start and pause are the example). Don't use long press; the shell owns it.
4. **Settings** is the panel body only. The shell draws the header, scroll and padding. Use the
   rows in `ui/Common.kt` (`Heading`, `SwitchRow`, `ChoiceRow`, `Stepper`) and `ColorPicker` so
   panels look alike. Wrap the body in `FlockTheme(accent = ...)` to tint it with the screen's color.
5. **Work off screen.** A swiped-away page leaves composition, and its coroutines stop. Store
   timestamps and derive the present from them (see `pomodoro/Pomodoro.kt`, `settle`). Poll the
   network or sensors inside `repeatOnLifecycle(STARTED)` so nothing runs while the app is hidden.
   To act while the page or app is closed (alarms, notifications, sound), follow `timer/`: the page
   only writes its state, and one idempotent `reconcile` makes the system match it.
6. **Tests.** Put the screen's rules in plain functions and test them under `src/test`.
   `ScreensTest` already checks that ids are unique and every default state saves and loads.
7. **Permissions** go in `src/main/AndroidManifest.xml`; ask for them at runtime from `Content`
   (see `planes/PlaneScreen.kt`).

Never rename a screen's `id`: it is the storage key and the key in the user's order.

## Conventions

- KDoc says what a thing is for and its contract. No comments that narrate the code.
- Keep pure rules (time math, parsing, state transitions) out of composables, and test them.
- External data is parsed at the boundary into typed classes (`planes/Aircraft.kt`). Inside the
  app, trust the types.
- Record any decision a future agent might undo by accident in `docs/decisions.md`.
