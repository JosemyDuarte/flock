# Mascot fixtures

Recorded from the J Office area of a real Home Assistant 2026.12.2 instance. Rerun the capture
with `scripts/ha-dump.py` (states) and `/api/history/period` (history); both need the token in
`~/.config/flock/ha-token`.

- `ha-states-2026-12-18.json`: raw `get_states` objects for the CO₂, temperature and humidity
  sensors, as the WebSocket API returned them.
- `ha-history-2026-12-16.json`: `/api/history/period` from 2026-12-16T13:00Z to 2026-12-18T13:00Z
  with `minimal_response&significant_changes_only=0`, for `sensor.j_office_co2`,
  `sensor.thermometer_j_office_temperature`, `sensor.thermometer_j_office_humidity` and
  `binary_sensor.j_office_presence`. Only the first row of each series carries attributes.
- `mood-timeline-2026-12-16.txt`: the mood changes `ReplayTest` gets from that history, one line
  per change (when its cause began, mood, readout). Regenerate with
  `./gradlew testDebugUnitTest --tests '*ReplayTest' -Dmascot.updateGolden=true` and review the diff.

## The sensors

| Entity | Device | Cadence in this window | Range |
| --- | --- | --- | --- |
| `sensor.j_office_co2` | Apollo MSR-2 (Sensirion SCD40, ESPHome, ASC on) | every 60 s, max gap 300 s | 483–1772 ppm |
| `sensor.thermometer_j_office_temperature` | Aqara lumi.weather (Zigbee) | on change, median 866 s, max gap 3624 s | 19.23–21.56 °C |

Neither went `unavailable` in this window. Over the 10 days before 2026-12-18, the CO₂ sensor was
unavailable once, for 1 s. The MSR-2's own DPS310 temperature is not used: it reads about 3 °C below
the Aqara thermometer and carries a 33.6 °C offset setting.
