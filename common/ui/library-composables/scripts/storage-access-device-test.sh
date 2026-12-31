#!/usr/bin/env bash
#
# storage-access-device-test.sh — runs StorageAccessGateDeviceTest on one attached device, each spec from a fresh
# install that has no access to the user's files.
#
# connectedAndroidDeviceTest can't do this: it installs the test APK with every runtime permission granted, so below
# API 30 there is nothing left to ask for and the specs skip. They can't take the access away themselves either,
# because Android kills the process that loses it, and the test with it. A skipped spec fails this script.
#
# Usage: storage-access-device-test.sh [--no-build]
#   --no-build   use the test APK that is already built
#
# Pick the device with ANDROID_SERIAL if more than one is attached. ADB names the adb to use;
# without it that is the one on the PATH, or else the Android SDK's.
# The output of each spec is kept in the module's build/storage-access-device-test/<spec>.log.
# Exit: 0 every spec passed, 1 a spec failed or skipped, 2 it could not run.
set -euo pipefail

MODULE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO="$(cd "$MODULE/../../.." && pwd)"
APK_DIR="$MODULE/build/outputs/apk/androidTest"
LOGS="$MODULE/build/storage-access-device-test"
PACKAGE="net.sigmabeta.sage.ui.library.test"
CLASS="net.sigmabeta.sage.ui.library.StorageAccessGateDeviceTest"

die() { echo "error: $*" >&2; exit 2; }

find_adb() {
  command -v adb && return
  local sdk="${ANDROID_HOME:-}"
  [ -n "$sdk" ] || sdk="$(sed -n 's/^sdk\.dir=//p' "$REPO/local.properties" 2>/dev/null || true)"
  [ -x "$sdk/platform-tools/adb" ] || die "adb not found; add it to the PATH, or set ADB or ANDROID_HOME"
  echo "$sdk/platform-tools/adb"
}

BUILD=1
case "${1:-}" in
  '') ;;
  --no-build) BUILD=0 ;;
  -h | --help) sed -n '3,16p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
  *) die "unknown option: $1" ;;
esac

ADB="${ADB:-$(find_adb)}"
if [ "$BUILD" -eq 1 ]; then
  "$REPO/gradlew" -p "$REPO" :common:ui:library-composables:packageAndroidDeviceTest || die "the test APK did not build"
fi
APK="$(find "$APK_DIR" -name '*.apk' 2>/dev/null | head -n 1)"
[ -n "$APK" ] || die "no test APK in $APK_DIR"

SDK="$("$ADB" shell getprop ro.build.version.sdk | tr -d '\r')" || die "no device; attach one or set ANDROID_SERIAL"
SPECS="aRefusalKeepsThePromptAndAGrantShowsTheContent aGrantLetsThePickerListSharedStorage"
# From API 30 the system has no dialog that a user could refuse for good.
[ "$SDK" -ge 30 ] || SPECS="$SPECS refusedForGoodTheButtonOpensTheAppsPageInSettings"

uninstall() { "$ADB" uninstall "$PACKAGE" >/dev/null 2>&1 || true; }
trap uninstall EXIT
mkdir -p "$LOGS"

# From `am instrument -r`: 0 is a pass, -4 a failed assumption, and every other negative code a failure. The exit
# status of adb says nothing about the specs.
verdict() {
  if grep -q '^INSTRUMENTATION_STATUS_CODE: -4' "$1"; then
    echo SKIPPED
  elif grep -qE '^INSTRUMENTATION_STATUS_CODE: -|^INSTRUMENTATION_FAILED|Process crashed' "$1"; then
    echo FAILED
  elif grep -q '^INSTRUMENTATION_STATUS_CODE: 0' "$1"; then
    echo PASSED
  else
    echo FAILED
  fi
}

failed=0
target=""
for spec in $SPECS; do
  uninstall
  # No -g: that is what would grant the permission.
  "$ADB" install -t "$APK" >/dev/null || die "the test APK did not install"
  [ -n "$target" ] || {
    # Below target SDK 30 the legacy storage flag makes no difference.
    target="$("$ADB" shell dumpsys package "$PACKAGE" | tr -d '\r' | grep -o 'targetSdk=[0-9]*' | head -n 1)" || true
    echo "API $SDK, test APK with ${target:-an unknown targetSdk}"
  }
  log="$LOGS/$spec.log"
  "$ADB" shell am instrument -w -r -e class "$CLASS#$spec" "$PACKAGE/androidx.test.runner.AndroidJUnitRunner" |
    tr -d '\r' >"$log" || true
  result="$(verdict "$log")"
  echo "API $SDK: $result $spec"
  if [ "$result" != PASSED ]; then
    failed=1
    cat "$log"
  fi
done
exit "$failed"
