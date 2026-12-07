#!/usr/bin/env bash
# Checks on a connected phone that the timer rings when Flock is not in front.
#   scripts/timer-device-check.sh <scenario>
#   scenarios: onscreen  swiped  background  killed  doze  timechange  reboot
# Starts the "1 min" preset (the "3 min" preset for reboot), puts the app in the scenario, waits
# past the end, and prints the expected end, when ringing started, and the lateness in ms.
# end_vs_expected compares the timer's own end with the end computed at the tap, which shows a
# clock change or reboot did not move it. The ring time comes from the "flock.timer" log line RingService writes when it starts.
set -euo pipefail
source "$(dirname "$0")/env.sh"
pkg=dev.chemi.flock
scenario="${1:?scenario}"

tap_text() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null
    local bounds
    bounds=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -m1 "text=\"$1\"" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
    [[ -n "$bounds" ]] || { echo "no \"$1\" on screen" >&2; exit 1; }
    read -r x1 y1 x2 y2 <<<"$bounds"
    adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
}

open_timer() {
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard
    sleep 1
    adb shell am start -f 0x34000000 -n $pkg/.MainActivity --es dev.chemi.flock.SCREEN timer >/dev/null
    sleep 2
}

on_screen() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null
    adb shell cat /sdcard/ui.xml | grep -q "text=\"$1\""
}

show_timer_page() {
    open_timer
    if on_screen "Dismiss"; then tap_text "Dismiss"; sleep 1; fi
    on_screen "$preset" || { echo "no \"$preset\" preset; reset the timer first" >&2; exit 1; }
}

wall_ms() { adb shell date +%s%3N | tr -d '\r'; }

preset="1 min"; length=60000
[[ "$scenario" == reboot ]] && { preset="3 min"; length=180000; }

adb logcat -c
show_timer_page
tap_text "$preset"
started=$(wall_ms)
expected=$((started + length))

case "$scenario" in
onscreen) ;;
swiped) adb shell input swipe 400 500 1800 500 200 ;;
background) adb shell input keyevent KEYCODE_HOME ;;
killed) adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am kill $pkg ;;
doze)
    adb shell input keyevent KEYCODE_HOME
    adb shell dumpsys battery unplug
    adb shell input keyevent KEYCODE_SLEEP
    sleep 3
    adb shell dumpsys deviceidle enable deep
    adb shell dumpsys deviceidle force-idle deep
    [[ "$(adb shell dumpsys deviceidle get deep | tr -d '\r')" == IDLE ]] || { echo "phone did not enter deep idle" >&2; exit 1; }
    ;;
timechange)
    adb shell settings put global auto_time 0
    adb shell cmd alarm set-time $(($(wall_ms) + 3600000))
    expected=$((expected + 3600000))
    ;;
reboot)
    adb reboot
    adb wait-for-device
    until [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]; do sleep 2; done
    ;;
esac

echo "dumpsys alarm:"
adb shell dumpsys alarm | grep -A2 "$pkg" | head -8 || true

while (($(wall_ms) < expected + 15000)); do sleep 2; done

[[ "$scenario" == doze ]] && echo "deep idle at the end: $(adb shell dumpsys deviceidle get deep | tr -d '\r')"
line=$(adb logcat -d -s flock.timer:I | grep -m1 "ring start" || true)
case "$scenario" in
doze) adb shell dumpsys deviceidle unforce; adb shell dumpsys battery reset; adb shell input keyevent KEYCODE_WAKEUP ;;
timechange) adb shell settings put global auto_time 1 ;;
esac
echo "scenario=$scenario expected=$expected"
if [[ -z "$line" ]]; then echo "RESULT: did not ring"; exit 1; fi
rang=$(sed -E 's/.*wall=([0-9]+).*/\1/' <<<"$line")
end=$(sed -E 's/.*end=([0-9]+).*/\1/' <<<"$line")
echo "end=$end rang=$rang late_ms=$((rang - end)) end_vs_expected_ms=$((end - expected))"
open_timer
tap_text "Dismiss"
echo "RESULT: rang"
