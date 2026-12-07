# Flock

A full-screen flip clock for a phone on a desk (`dev.chemi.flock`).

- Split-flap cards for hours and minutes, and seconds if you want them. They follow the phone's
  12/24 h setting.
- Digit changes can flip like a split-flap card, slide, fade or switch instantly, over 0.2 to 1.5 s.
- **Moments** change the clock's color at set times, for example green at 10:00 "Morning tea",
  yellow at 12:00 "Lunch" and red at 18:00 "End of work". The color fades in over 1.5 s, the cards
  hop, and the moment's label shows under the clock. Before the first moment of the day the clock
  uses the base color.
- A line along the bottom fills through the work slot (9:00 to 18:00 by default), with a tick for
  each moment and the time left beside it.
- Landscape, immersive, screen kept on, and a slow drift of up to 8 px each minute against OLED
  burn-in.

Tap anywhere to open the settings beside the clock. Changes apply as you make them. Back or a tap on
the clock closes them. Settings are kept as one JSON string in SharedPreferences. If the stored
JSON is unreadable, Flock starts from the defaults.

## Build

```sh
source scripts/env.sh
./gradlew assembleDebug testDebugUnitTest ktlintCheck
adb install -r build/outputs/apk/debug/Flock-debug.apk
```

## Code

All sources live in `src/main/java/dev/chemi/flock/`.

| File | What it holds |
| --- | --- |
| `FlockSettings.kt` | The settings model, its invariants and the JSON boundary |
| `Schedule.kt` | Plain-Kotlin rules: the active moment, work-slot progress and its text |
| `ClockFace.kt`, `CardPainter.kt` | The cards, their digit animations and the moment hop |
| `FlockScreen.kt` | The screen: clock, label, work line, burn-in drift, color fades |
| `SettingsPanel.kt`, `Pickers.kt` | The settings panel, color picker and time dialog |
