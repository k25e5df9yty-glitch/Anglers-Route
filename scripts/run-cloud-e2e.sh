#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname -- "$0")/.."
if [[ -z "${ANDROID_HOME:-}" || -z "${JAVA_HOME:-}" ]]; then
    source ./android-env.sh
fi

adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
serial="${ANDROID_SERIAL:-}"
started_pid=
launch_avd=
emulator_log=
app=dev.anglersroute.e2e
runner="$app.test/androidx.test.runner.AndroidJUnitRunner"

cleanup() {
    if [[ -n "$started_pid" ]]; then
        kill "$started_pid" 2>/dev/null || true
        wait "$started_pid" 2>/dev/null || true
    fi
    if [[ -n "$emulator_log" && ! -s "$emulator_log" ]]; then rm -f "$emulator_log"; fi
}
trap cleanup EXIT

if [[ -n "${ANDROID_E2E_AVD:-}" && -z "$serial" ]]; then
    if [[ ! -x "$emulator" ]]; then
        echo "Android Emulator is missing from $ANDROID_HOME." >&2
        exit 2
    fi
    if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
        echo "Cloud emulator requires a host with access to /dev/kvm. Set ANDROID_SERIAL to an existing emulator if available." >&2
        exit 2
    fi
    serial="emulator-${ANDROID_E2E_PORT:-5556}"
    launch_avd=1
fi

if [[ -z "$serial" ]]; then
    mapfile -t candidates < <("$adb" devices | awk '$1 ~ /^emulator-/ && $2 == "device" {print $1}')
    if [[ "${#candidates[@]}" != 1 ]]; then
        echo "Connect one disposable API 35+ emulator, or set ANDROID_SERIAL or ANDROID_E2E_AVD." >&2
        exit 2
    fi
    serial="${candidates[0]}"
fi

if [[ ! "$serial" =~ ^emulator-[0-9]+$ ]]; then
    echo "Use an Android emulator serial such as emulator-5556." >&2
    exit 2
fi
lock_dir="${XDG_RUNTIME_DIR:-${HOME:?}/.cache}/anglers-route"
mkdir -p -m 700 "$lock_dir"
exec 9>"$lock_dir/$serial.lock"
if ! flock -n 9; then
    echo "An E2E run already uses $serial." >&2
    exit 2
fi

if [[ -n "$launch_avd" ]]; then
    if "$adb" devices | awk -v target="$serial" '$1 == target { found=1 } END { exit !found }'; then
        echo "$serial is already in use. Set ANDROID_SERIAL to reuse it or choose another ANDROID_E2E_PORT." >&2
        exit 2
    fi
    emulator_log="$(mktemp "${TMPDIR:-/tmp}/anglers-e2e-emulator.XXXXXXXX.log")"
    "$emulator" -avd "$ANDROID_E2E_AVD" -port "${serial#emulator-}" -read-only \
        -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect 9>&- >"$emulator_log" 2>&1 &
    started_pid=$!
fi

target=("$adb" -s "$serial")
boot_ready=
for ((attempt=0; attempt<90; attempt++)); do
    if [[ -n "$started_pid" ]] && ! kill -0 "$started_pid" 2>/dev/null; then break; fi
    if [[ "$("${target[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
        boot_ready=1
        break
    fi
    sleep 2
done
if [[ -z "$boot_ready" ]]; then
    echo "Android did not complete boot: $serial" >&2
    if [[ -n "$emulator_log" ]]; then echo "Emulator log: $emulator_log" >&2; fi
    exit 2
fi
sdk=$("${target[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
if [[ "$("${target[@]}" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 || "$sdk" -lt 35 ]]; then
    echo "Select a disposable Android emulator running API 35 or newer." >&2
    exit 2
fi

./gradlew --no-daemon assembleE2e assembleE2eAndroidTest
"${target[@]}" install -r app/build/outputs/apk/e2e/app-e2e.apk
"${target[@]}" install -r app/build/outputs/apk/androidTest/e2e/app-e2e-androidTest.apk
"${target[@]}" shell input keyevent KEYCODE_WAKEUP
"${target[@]}" shell wm dismiss-keyguard

reset_fixture() {
    "${target[@]}" shell pm clear "$app" | tr -d '\r' | grep -Fxq Success || return 1
    if [[ "${1:-}" == grant-location ]]; then
        "${target[@]}" shell pm grant "$app" android.permission.ACCESS_COARSE_LOCATION || return 1
        "${target[@]}" shell pm grant "$app" android.permission.ACCESS_FINE_LOCATION || return 1
    fi
}

failures=()
record_failure() {
    failures+=("$1")
    printf 'FAIL: %s\n' "$1" >&2
}

run_test() {
    local output
    output=$("${target[@]}" shell am instrument -w -r -e class "dev.anglersroute.$1" "$runner") || return 1
    printf '%s\n' "$output"
    grep -q '^OK (1 test)' <<<"$output"
}

run_isolated() {
    local method=$1
    if ! reset_fixture "${2:-}" || ! run_test "$method"; then
        record_failure "$method"
    fi
}

run_across_restart() {
    local first=$1 second=$2
    if reset_fixture "${3:-}" && run_test "$first"; then
        if ! "${target[@]}" shell am force-stop "$app" || ! run_test "$second"; then
            record_failure "$second"
        fi
    else
        record_failure "$first (relaunch check skipped)"
    fi
}

run_across_restart 'JournalEndToEndTest#recordTripWithPhoto' 'JournalEndToEndTest#verifyTripAfterRelaunch' grant-location
run_across_restart 'SettingsRoutesEndToEndTest#recordingConditionsSettingSurvivesActivityRelaunch' \
    'SettingsRoutesEndToEndTest#verifyRecordingConditionsAfterProcessRelaunch'
run_across_restart 'SavedPlacesEndToEndTest#savesHomeAndAnotherEditedLocation' \
    'SavedPlacesEndToEndTest#restoresBothPlacesAfterProcessRestartAndDeletesOnlyHome'
run_isolated 'SavedPlacesEndToEndTest#switchesFromSavedLocationToGpsAndBackToHome'

for method in \
    opensAndCancelsPhotoEditorFromEveryTab \
    filtersClearsAndCancelsSearchFromBothLists \
    calendarOpensSingleTripAndOffersChoiceForSharedDay \
    tripEditsOnlyPersistWhenSaved \
    rejectedLocationPermissionLeavesRecordingStoppedAndCanRetry; do
    run_isolated "JournalNavigationEndToEndTest#$method"
done

for method in pickerCancelKeepsUnsavedEditor photoWithoutExifCanBeAttachedAndEdited rejectsInvalidMeasurements timelineSortsByCaptureTime; do
    run_isolated "CatchRoutesEndToEndTest#$method"
done

for method in opensBothRouteEntrancesAndScrubsAcrossGpsGap addsAndEditsPointNoteAtRecordedPosition \
    confirmsAndCorrectsParkingWithActualTrackPoints backgroundMapExplainsConsentAndCanBeCancelled; do
    run_isolated "ActionRoutesEndToEndTest#$method"
done

for method in bluetoothPermissionDenialExplainsHowToSelectCar unpairedBluetoothAllowsClosingAndClearingCarSelection \
    notificationPermissionDenialAndGrantAreReflectedInAndroid \
    tackleCatalogRejectsDuplicatesAndKeepsHistoricalCatchAfterRemoval; do
    run_isolated "SettingsRoutesEndToEndTest#$method"
done

if (( ${#failures[@]} > 0 )); then
    printf '%s\n' 'Cloud E2E failures:' "${failures[@]}" >&2
    exit 1
fi
