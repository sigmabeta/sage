#!/usr/bin/env bash
#
# device-common.sh — the shared engine behind an app's per-axis on-device benchmark scripts
# (<app>/scripts/benchmark/device-<axis>.sh). Sourced, never run directly.
#
# A wrapper sets the variables below and calls `benchmark_device_main "$@"`:
#
#   required
#     AXIS                  the perfbench axis id ("ui", "startup", ...)
#     TEST_CLASS            the fully-qualified instrumentation test class that measures the axis
#   optional — the defaults suit an app that keeps SAGE at <app>/sage and the benchmark module at
#   :benchmark; a wrapper names one of these only to differ from them
#     ROOT                  the app's root directory (the Gradle root). Default: the superproject of
#                           the SAGE checkout this file lives in, i.e. four levels above this script's
#                           directory (<app>/sage/testing/perfbench/scripts -> <app>).
#     BENCHMARK_TASK        the Gradle task that runs instrumentation tests on every device.
#                           Default: :benchmark:connectedBenchmarkAndroidTest
#     ADDITIONAL_OUT        the directory AGP writes the tests' additional output to (where the
#                           axis's result document lands); absolute, or relative to ROOT.
#                           Default: benchmark/build/outputs/connected_android_test_additional_output
#     PRE_RUN_HOOK          a command run once per device before its measurement (see below):
#                           a function the wrapper defines, or the path of an executable. A relative
#                           path, a bare file name included, is read from ROOT; a bare name that is
#                           not there is looked up on PATH. Unset: no hook, and the run is unchanged.
#   Any other variable the wrapper sets is ignored.
#
# The smallest wrapper, at <app>/scripts/benchmark/device-ui.sh, is:
#
#   #!/usr/bin/env bash
#   AXIS="ui"
#   TEST_CLASS="com.example.app.benchmark.UiScrollBenchmark"
#   source "${BASH_SOURCE[0]%/*}/../../sage/testing/perfbench/scripts/device-common.sh"
#   benchmark_device_main "$@"
#
# The source line has no whitespace before the `sage/…` path on purpose: a farm runner recognises
# SAGE's harness by that line. Keep the wrapper at scripts/benchmark/device-<axis>.sh too, because
# that path is how the runner starts it.
#
# Pre-run hook: per-device setup that belongs to the app, such as pushing a data set onto the phone.
#   when      once per device per run (a --scenario run included), after the wake/lock commands and
#             before Gradle starts. Never for --help, a usage error, no device or a device attached
#             over two transports: nothing is measured there.
#   called as `"$PRE_RUN_HOOK" <serial> <axis> <label> <out-dir>`, with the same four values in
#             ANDROID_SERIAL (so a bare `adb` in it addresses that phone), PERFBENCH_SERIAL,
#             PERFBENCH_AXIS, PERFBENCH_DEVICE_LABEL and PERFBENCH_OUT_DIR. <label> is the device label
#             the results use (<model>-<abi>); <out-dir> is the run's directory (build/perfbench-device/
#             <axis>/, or its scenario-<id>/ subdirectory), created for it, for the hook's own files.
#             stdin is /dev/null; stdout and stderr are shown. It runs in a subshell, so nothing it
#             sets reaches the run, and it is called for one device at a time, in attach order.
#   exit 0    the device is ready.
#   exit 3    skip this device: flagged, not a failure. The others are measured; if none is left the
#             run exits 3 and Gradle is never started.
#   other     the setup failed for this device: it is reported, and no result is kept for it. The
#             other devices are measured, then the run exits 1. If no device is left, Gradle is never
#             started and the run exits 1. AGP still runs the test on every attached phone (see
#             below), so a failed or skipped device's document is thrown away, not kept.
# Two phones of one model share a result label; one cleared phone keeps that label's results.
#
# It runs the axis once on EVERY attached device: only that axis's test class (AGP fans out to all
# connected devices, in the reused Gradle daemon), and keeps each device's result document under
# build/perfbench-device/<axis>/current/<label>/results-<axis>.json. It measures and reports; it does
# not judge the numbers. Each device with a document gets one `<label>  measured` line.
#
# The device set is deliberately NOT pinned to one serial: AGP's `--serial` option throws
# UnsupportedOperationException on AGP 9, and the ANDROID_SERIAL environment is read at
# configuration time, so a reused Gradle daemon can never see a newly exported value. Fan-out needs
# neither. (A device attached over two transports — e.g. mDNS and IP — would be run twice and
# collide, so that is detected and the run is skipped with a flag.)
#
# Exit codes, shared by every axis script:
#   0  every attached device that was ready produced a result (devices the hook skipped are flagged)
#   1  failed — the test run produced no result for a device, or the pre-run hook failed on one
#   2  usage error (bad option, missing wrapper variable)
#   3  skipped — no device, or a device attached over two transports; a FLAG, not a failure
#
# A single Scenario (`--scenario <id>`) is measured alone, for quick feedback while working on one
# surface. It writes under <out>/scenario-<id>/ only, and leaves <out>/current/ and the log of the
# last full run untouched.
#
# Instrumentation arguments passed to the test class (the library reads them; wire them in the app's
# benchmark module through `androidx.test.platform.app.InstrumentationRegistry`):
#   net.sigmabeta.sage.perfbench.iterations   measured iterations per scenario (always passed; default 5)
#   net.sigmabeta.sage.perfbench.scenario     a scenario id; present only for a single-Scenario run.
#                                             Absent means every scenario of the axis.
# Both are passed as `-Pandroid.testInstrumentationRunnerArguments.<name>=<value>`.
set -uo pipefail

# ---- defaults: a wrapper names only what is its own ------------------------
# Set a variable before sourcing to override it. The three assignments are plain literals on
# purpose: a farm runner reads an app wrapper's ADDITIONAL_OUT as text, and when the wrapper omits
# it, the path this file falls back to must be the one the runner assumes.
BENCHMARK_TASK="${BENCHMARK_TASK:-:benchmark:connectedBenchmarkAndroidTest}"
ADDITIONAL_OUT="${ADDITIONAL_OUT:-benchmark/build/outputs/connected_android_test_additional_output}"
if [ -z "${ROOT:-}" ]; then
  # The app root is the superproject of the SAGE checkout this file lives in (<app>/sage/…). A
  # wrapper whose SAGE lives elsewhere sets ROOT itself.
  ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
fi

EXIT_PASS=0
EXIT_FAIL=1
EXIT_USAGE=2
EXIT_SKIP=3

ARG_ITERATIONS="net.sigmabeta.sage.perfbench.iterations"
ARG_SCENARIO="net.sigmabeta.sage.perfbench.scenario"

ITERATIONS=5
SCENARIO=""

if [ -t 1 ]; then R=$'\e[31m'; G=$'\e[32m'; Y=$'\e[33m'; B=$'\e[1m'; Z=$'\e[0m'; else R= G= Y= B= Z=; fi

die() { echo "${R}error:${Z} $*" >&2; exit "$EXIT_FAIL"; }
usage() { echo "${R}error:${Z} $*" >&2; exit "$EXIT_USAGE"; }
flag() { echo "${Y}flag:${Z} $*" >&2; }
skip() { flag "$1"; exit "$EXIT_SKIP"; }

# Checks the wrapper's variables and derives the paths. Exits 2 on a missing or malformed one,
# naming it, so a wrapper typo is not mistaken for a benchmark failure.
configure_device_script() {
  local name
  for name in AXIS TEST_CLASS; do
    [ -n "${!name:-}" ] || usage "device-common.sh: the wrapper must set $name"
  done
  [ -d "$ROOT" ] || usage "device-common.sh: ROOT is not a directory: ${ROOT:-<unset>}"
  ROOT="$(cd "$ROOT" && pwd)"
  case "$AXIS" in
    *[!A-Za-z0-9._-]*) usage "device-common.sh: AXIS must match [A-Za-z0-9._-]+ (was '$AXIS')" ;;
  esac

  case "$ADDITIONAL_OUT" in
    /*) ;;
    *) ADDITIONAL_OUT="$ROOT/$ADDITIONAL_OUT" ;;
  esac

  OUT="$ROOT/build/perfbench-device/$AXIS"
  RESULT_FILE="results-$AXIS.json"
  cd "$ROOT" || usage "cannot enter ROOT: $ROOT"

  resolve_pre_run_hook
}

# Checks PRE_RUN_HOOK and makes a path in it absolute. A function wins; then a relative path, a bare
# file name included, is read against ROOT (the wrapper's own place), not the caller's directory; then
# a bare name is looked up on PATH. Something at the ROOT path that can't be run is an error, so a
# forgotten chmod never runs another program of that name.
resolve_pre_run_hook() {
  local path
  PRE_RUN_HOOK="${PRE_RUN_HOOK:-}"
  [ -n "$PRE_RUN_HOOK" ] || return 0
  declare -F "$PRE_RUN_HOOK" >/dev/null 2>&1 && return 0
  case "$PRE_RUN_HOOK" in
    /*) path="$PRE_RUN_HOOK" ;;
    *) path="$ROOT/$PRE_RUN_HOOK" ;;
  esac
  if [ -f "$path" ] && [ -x "$path" ]; then
    PRE_RUN_HOOK="$path"
    return 0
  fi
  case "$PRE_RUN_HOOK" in
    */*) ;;
    *) if [ ! -e "$path" ] && command -v "$PRE_RUN_HOOK" >/dev/null 2>&1; then return 0; fi ;;
  esac
  usage "device-common.sh: PRE_RUN_HOOK is not an executable file or a function (was '$PRE_RUN_HOOK')"
}

# Devices the pre-run hook kept out of the run, and the result labels that follow from it.
HOOK_FAILED_LABELS=""
HOOK_SKIPPED_LABELS=""
HOOK_EXCLUDED_LABELS=""

# Runs PRE_RUN_HOOK once for each serial in $1 (newline-separated). Sets HOOK_READY to the serials it
# cleared (newline-separated) and the HOOK_*_LABELS variables to the rest; see "Pre-run hook" in the
# header for the contract. Not called in a command substitution: it sets globals.
#
# The hook gets `</dev/null`: `adb shell` inside it would otherwise read the rest of the device list
# from this loop. It runs in a subshell, so its ANDROID_SERIAL and PERFBENCH_* variables (and a `cd`
# or `exit` of its own) never reach the run.
run_pre_run_hooks() {
  local s label rc ready_labels=""
  HOOK_READY=""
  HOOK_FAILED_LABELS=""
  HOOK_SKIPPED_LABELS=""
  HOOK_EXCLUDED_LABELS=""
  mkdir -p "$RUN_DIR"
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    label="$(device_label_for "$s")"
    echo "==> Pre-run hook for $label ($s)"
    (
      export ANDROID_SERIAL="$s" PERFBENCH_SERIAL="$s" PERFBENCH_AXIS="$AXIS" \
        PERFBENCH_DEVICE_LABEL="$label" PERFBENCH_OUT_DIR="$RUN_DIR"
      "$PRE_RUN_HOOK" "$s" "$AXIS" "$label" "$RUN_DIR"
    ) </dev/null
    rc=$?
    case "$rc" in
      0)
        HOOK_READY="$HOOK_READY$s"$'\n'
        ready_labels="$ready_labels$label"$'\n'
        ;;
      "$EXIT_SKIP")
        flag "$label: skipped by the pre-run hook (exit $rc) — nothing is measured for it ($s)"
        HOOK_SKIPPED_LABELS="$HOOK_SKIPPED_LABELS $label"
        HOOK_EXCLUDED_LABELS="$HOOK_EXCLUDED_LABELS$label"$'\n'
        ;;
      *)
        flag "$label: pre-run hook failed (exit $rc) — nothing is measured for it ($s)"
        HOOK_FAILED_LABELS="$HOOK_FAILED_LABELS $label"
        HOOK_EXCLUDED_LABELS="$HOOK_EXCLUDED_LABELS$label"$'\n'
        ;;
    esac
  done <<<"$1"
  # Two phones of one model share a label, so their results cannot be told apart: when one is
  # cleared its label is not excluded.
  local kept="" l
  while IFS= read -r l; do
    [ -n "$l" ] || continue
    case $'\n'"$ready_labels" in *$'\n'"$l"$'\n'*) continue ;; esac
    kept="$kept$l"$'\n'
  done <<<"$HOOK_EXCLUDED_LABELS"
  HOOK_EXCLUDED_LABELS="$kept"
}

# Whether $1 is a result label of a device the hook kept out. A label shared with a device that was
# cleared (two phones of one model) is not excluded: their results cannot be told apart.
hook_excluded() {
  case $'\n'"$HOOK_EXCLUDED_LABELS"$'\n' in *$'\n'"$1"$'\n'*) return 0 ;; esac
  return 1
}

# Where this run's log and current/ go. A full run owns $OUT; a single-Scenario run keeps to its own
# subdirectory so it can never overwrite the full run's results or log.
set_run_dirs() {
  RUN_DIR="$OUT"
  [ -z "$SCENARIO" ] || RUN_DIR="$OUT/scenario-$SCENARIO"
  CURRENT="$RUN_DIR/current"
}

# The device label of one result document, from its fingerprint (model + ABI): the same key as
# device_label_for, read from the document instead of the phone.
result_label_for() {
  # -j (no trailing newline) so tr's complement doesn't turn the newline into a stray trailing '_'.
  local label
  label="$(jq -jr '"\(.machine.model)-\(.machine.abi)"' "$1" 2>/dev/null | tr -c 'A-Za-z0-9._-' '_')"
  printf '%s' "${label:-unknown}"
}

# The harness's device label for an attached serial: `<model>-<abi>` with every character outside
# [A-Za-z0-9._-] replaced by '_'. It is the key the result documents and the time-series device tag
# share, so a device with no document can still be named.
device_label_for() {
  local serial="$1" model abi
  model="$(bounded_probe adb -s "$serial" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
  abi="$(bounded_probe adb -s "$serial" shell getprop ro.product.cpu.abi 2>/dev/null | tr -d '\r')"
  # -c on a newline-less printf, so the complement does not turn a trailing newline into '_'.
  printf '%s-%s' "$model" "$abi" | tr -c 'A-Za-z0-9._-' '_'
}

# The benchmark's own explanation for a device that produced no document, given the device's raw
# ro.product.model and (optionally) its adb serial. Two places hold it, tried in this order:
#   1. A macrobenchmark device-state refusal (LOW-BATTERY, a locked screen) writes its reason into
#      that device's message file under $ADDITIONAL_OUT.
#   2. Any other failing test (e.g. a startup trace that cannot be analysed) writes no message
#      file; AGP records it only in that device's JUnit XML, in a sibling tree of $ADDITIONAL_OUT:
#      .../androidTest-results/<kind>/<variant>/TEST-<model> - <release>.xml
device_note() {
  local model="$1" serial="${2:-}" dir file note
  [ -n "$model" ] || return 0
  dir="$(find "$ADDITIONAL_OUT" -maxdepth 4 -type d -name "$model - *" 2>/dev/null | head -1)"
  if [ -n "$dir" ]; then
    file="$(find "$dir" -maxdepth 1 -name 'additionaltestoutput.benchmark.message_*' 2>/dev/null | head -1)"
    if [ -n "$file" ]; then
      note="$(grep -m1 -E 'ERRORS \(not suppressed\)|low battery|Unable to|java\.lang\.' "$file" 2>/dev/null |
        tr -d '\r' | cut -c1-200)"
      if [ -n "$note" ]; then
        printf '%s' "$note"
        return 0
      fi
    fi
  fi
  junit_failure_note "$model" "$serial"
}

# The first failing test's "<test name>: <first line of its failure>" from the device's JUnit XML,
# or nothing. The variant segment is not hard-coded. Several attached devices can share a model and
# so a file-name pattern; the XML's `device` property (the serial, ':' written as '_') tells them
# apart, and with more than one candidate and no match nothing is guessed.
junit_failure_note() {
  local model="$1" serial="$2" results want f candidates="" count=0 file="" dev
  results="$(dirname "$ADDITIONAL_OUT")/androidTest-results"
  [ -d "$results" ] || return 0
  want="$(printf '%s' "$serial" | tr ':' '_')"
  while IFS= read -r f; do
    [ -n "$f" ] || continue
    candidates="$candidates$f"$'\n'
    count=$((count + 1))
    dev="$(sed -n -E 's/.*<property name="device" value="([^"]*)".*/\1/p' "$f" 2>/dev/null | head -1)"
    if [ -n "$want" ] && [ "$dev" = "$want" ]; then
      file="$f"
      break
    fi
    # A lone file with no device property cannot be told apart from anything: it is the one.
    if [ "$count" -eq 1 ] && [ -z "$dev" ]; then file="$f"; fi
  done <<<"$(find "$results" -type f -name "TEST-$model - *.xml" 2>/dev/null | LC_ALL=C sort)"
  [ -n "$file" ] || return 0
  awk '
    /<testcase / {
      name = $0
      sub(/.*<testcase( [^>]*)? name="/, "", name); sub(/".*/, "", name)
    }
    /<(failure|error)([ >\/]|$)/ {
      line = $0
      msg = ""
      if (match(line, /message="[^"]*"/)) msg = substr(line, RSTART + 9, RLENGTH - 10)
      sub(/^.*<(failure|error)[^>]*>/, "", line)
      sub(/<\/(failure|error)>.*$/, "", line)
      if (line == "" || line ~ /^[ \t]*$/) line = msg
      gsub(/&lt;/, "<", line); gsub(/&gt;/, ">", line); gsub(/&quot;/, "\"", line); gsub(/&amp;/, "\\&", line)
      printf "%s: %s", name, line
      exit
    }
  ' "$file" 2>/dev/null | tr -d '\r' | cut -c1-200
}

# Whether a device's note says the phone itself refused (battery, locked or sleeping screen), the
# only causes "charge and unlock" is the right advice for.
note_is_device_state() {
  printf '%s' "$1" | grep -qiE 'battery|unlock|locked|keyguard|lock screen'
}

# `timeout` is GNU coreutils; macOS ships none by default. It only bounds the cheap hardware-id
# probe, so fall back to a plain call rather than making the whole axis unavailable.
#
# stdin is /dev/null: every caller probes inside a `while read … done <<<"$online"` loop, and
# `adb shell` would otherwise read the rest of the device list, so only the first device was probed.
bounded_probe() {
  if command -v timeout >/dev/null 2>&1; then
    timeout 20 "$@" </dev/null
  else
    "$@" </dev/null
  fi
}

# Runs the axis once on every attached device and copies each device's document to
# $CURRENT/<label>/, under a space-free name the label gives it.
measure_axis() {
  local bench_rc=0 f label what
  local -a gradle_args
  what="the $AXIS benchmark (${TEST_CLASS##*.})"
  [ -z "$SCENARIO" ] || what="the $AXIS benchmark (${TEST_CLASS##*.}), scenario $SCENARIO only,"
  # No serial is passed: AGP fans the benchmark task out to every attached device, which keeps the
  # reused Gradle daemon in play (see the header on why pinning a serial doesn't).
  echo "==> Running $what on all devices"
  gradle_args=(
    --console=plain
    "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS"
    "-Pandroid.testInstrumentationRunnerArguments.$ARG_ITERATIONS=$ITERATIONS"
  )
  [ -z "$SCENARIO" ] || gradle_args+=("-Pandroid.testInstrumentationRunnerArguments.$ARG_SCENARIO=$SCENARIO")
  # AGP's per-device JUnit XML lives in a sibling tree; clear it too, so a failure read after the run
  # is this run's and never an earlier run's (deleting beats comparing mtimes: no clock to trust).
  rm -rf "$ADDITIONAL_OUT" "$(dirname "$ADDITIONAL_OUT")/androidTest-results"
  # tee needs the run dir to exist; on a fresh checkout nothing has created it yet, and under pipefail
  # a failed tee would read as a failed benchmark.
  mkdir -p "$RUN_DIR"
  ./gradlew "${gradle_args[@]}" "$BENCHMARK_TASK" 2>&1 |
    tee "$RUN_DIR/last-run.log" || bench_rc=$?
  if [ "$bench_rc" -ne 0 ]; then
    # One phone refusing to start fails the whole Gradle task: macrobenchmark's LOW-BATTERY and other
    # device-state checks abort that device's test, and AGP treats the task as failed. The phones
    # that did measure have already written their documents, so keep them — the refusal belongs to
    # one cell, not to everyone else's measurement.
    echo "${Y}warning:${Z} the benchmark task exited $bench_rc — keeping the results it produced"
  fi

  while IFS= read -r f; do
    [ -n "$f" ] || continue
    label="$(result_label_for "$f")"
    # AGP measures every attached device, including one the pre-run hook failed or skipped: its
    # document is not kept, so no result is reported for a device that was never set up.
    hook_excluded "$label" && continue
    mkdir -p "$CURRENT/$label"
    cp "$f" "$CURRENT/$label/$RESULT_FILE"
  done <<<"$(find "$ADDITIONAL_OUT" -name "$RESULT_FILE" -type f 2>/dev/null | sort)"
}

print_help() {
  cat <<EOF
device-$AXIS.sh — run the on-device $AXIS benchmark on every attached device and keep the results.

Runs $BENCHMARK_TASK filtered to $TEST_CLASS on all connected
devices, once, and keeps each device's result document. It fails when a device produces no result.
A missing device is a flag (exit 3), not a failure.

Usage:
  scripts/benchmark/device-$AXIS.sh [options]

Options:
  --scenario <id>      measure only this scenario; the last full run's results are left untouched
  --iterations <n>     measured iterations per scenario                              (default: 5)

Artifacts: build/perfbench-device/$AXIS/ (current/<device>/$RESULT_FILE and last-run.log).
A single-scenario run writes build/perfbench-device/$AXIS/scenario-<id>/ instead.
EOF
  if [ -n "$PRE_RUN_HOOK" ]; then
    echo
    echo "The app runs a pre-run hook on each device before measuring (exit 3 from it skips the device)."
  fi
}

# ---- the one entry point a wrapper calls -----------------------------------
benchmark_device_main() {
  configure_device_script

  # ---- arg parsing ---------------------------------------------------------
  while [ $# -gt 0 ]; do
    case "$1" in
      -h|--help) print_help; return 0 ;;
      --scenario) [ $# -ge 2 ] || usage "--scenario needs a value"; SCENARIO="$2"; shift ;;
      --scenario=*) SCENARIO="${1#--scenario=}" ;;
      --iterations) [ $# -ge 2 ] || usage "--iterations needs a value"; ITERATIONS="$2"; shift ;;
      --iterations=*) ITERATIONS="${1#--iterations=}" ;;
      -*) usage "unknown option: $1" ;;
      *) usage "unexpected argument: $1" ;;
    esac
    shift
  done

  case "$ITERATIONS" in
    '' | *[!0-9]* | 0) usage "--iterations must be a positive integer (was '$ITERATIONS')" ;;
  esac
  # The id becomes a directory name and a Gradle argument, so keep it to plain characters.
  case "$SCENARIO" in
    *[!A-Za-z0-9._-]*) usage "--scenario must match [A-Za-z0-9._-]+ (was '$SCENARIO')" ;;
  esac
  set_run_dirs

  command -v adb >/dev/null || die "adb not found on PATH"
  command -v jq >/dev/null || die "jq not found on PATH (needed to read the result documents)"

  # ---- the device set ------------------------------------------------------
  # Run on everything attached. But one phone can be attached over two transports at once (mDNS and
  # IP); AGP would then run two sessions on it and collide. Group the online serials by hardware
  # serial (ro.serialno) and skip if any device appears twice.
  #
  # Plain newline-separated strings rather than arrays: macOS bash 3.2 errors on `${#empty[@]}` under
  # `set -u`, and this script is also run on macOS.
  local online
  online="$(adb devices | awk 'NR > 1 && $2 == "device" { print $1 }')"
  [ -n "$online" ] || skip "no device attached — attach a physical device (or fix adb authorization) and re-run"

  local device_count
  device_count="$(printf '%s\n' "$online" | wc -l | tr -d ' ')"

  local pairs=""
  local serial hw
  while IFS= read -r serial; do
    [ -n "$serial" ] || continue
    hw="$(bounded_probe adb -s "$serial" shell getprop ro.serialno 2>/dev/null | tr -d '\r')"
    [ -n "$hw" ] || hw="$serial"
    # Tab-separated so a serial containing spaces stays a single field.
    pairs="$pairs$hw"$'\t'"$serial"$'\n'
  done <<<"$online"

  local duplicated
  duplicated="$(printf '%s' "$pairs" | cut -f1 | sort | uniq -d)"
  if [ -n "$duplicated" ]; then
    skip "a device is attached over more than one transport ($(printf '%s' "$duplicated" | tr '\n' ' ')) — adb disconnect the duplicate(s) and re-run"
  fi

  echo "${B}On-device $AXIS benchmark${Z} — $device_count device(s): $(printf '%s' "$online" | tr '\n' ' ')"

  # A dozing phone draws nothing: a startup axis never sees first content and a scroll axis records
  # no frames, so the measurement fails for a reason that has nothing to do with the code. A phone
  # in an unattended rig is plugged in, so `stayon` keeps it awake for the whole axis instead of letting the screen
  # time out between iterations — nothing new here touches the screen, so a plain wake is not enough.
  # Every command below is idempotent. Best effort: a device that stays asleep shows up in the
  # per-device report below rather than failing here.
  #
  # The UI scenarios drive portrait layouts, so auto-rotate goes off and the natural rotation is
  # pinned too: a phone lying on its side otherwise turns the app to landscape, a different layout
  # from the one earlier runs measured. This must happen here, before the instrumentation connects.
  # When UiAutomation disconnects it restores the rotation state it saw at connect, so a lock set
  # only inside the test is undone at the end. Nothing turns auto-rotate back on afterwards.
  local s
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    # </dev/null: `adb shell` would otherwise read the rest of the device list from this loop's
    # stdin, so only the first device was woken.
    adb -s "$s" shell svc power stayon true </dev/null >/dev/null 2>&1
    adb -s "$s" shell input keyevent KEYCODE_WAKEUP </dev/null >/dev/null 2>&1
    adb -s "$s" shell wm dismiss-keyguard </dev/null >/dev/null 2>&1
    adb -s "$s" shell settings put system accelerometer_rotation 0 </dev/null >/dev/null 2>&1
    adb -s "$s" shell settings put system user_rotation 0 </dev/null >/dev/null 2>&1
  done <<<"$online"

  # ---- the app's own per-device setup --------------------------------------
  # After the wake, so the hook finds an awake phone; before anything is measured. Unset: nothing
  # here runs and no extra adb call is made. A hook that left no device ready ends the run now.
  local ready="$online"
  if [ -n "$PRE_RUN_HOOK" ]; then
    run_pre_run_hooks "$online"
    ready="${HOOK_READY%$'\n'}"
    if [ -z "$ready" ]; then
      if [ -n "$HOOK_FAILED_LABELS" ]; then
        echo "${R}${B}x the pre-run hook failed on${HOOK_FAILED_LABELS}${Z} — no device was left to measure"
        return "$EXIT_FAIL"
      fi
      skip "the pre-run hook skipped every device (${HOOK_SKIPPED_LABELS# })"
    fi
  fi

  # ---- run this axis on every device ---------------------------------------
  rm -rf "$CURRENT"
  mkdir -p "$CURRENT"
  measure_axis

  # ---- one line per device that produced a document ------------------------
  local measured=0
  local dir label
  for dir in "$CURRENT"/*/; do
    [ -f "$dir$RESULT_FILE" ] || continue
    label="$(basename "$dir")"
    if [ -n "$SCENARIO" ]; then
      printf '    %-24s measured scenario %s → %s\n' "$label" "$SCENARIO" "$CURRENT/$label/$RESULT_FILE"
    else
      printf '    %-24s %smeasured%s\n' "$label" "$G" "$Z"
    fi
    measured=$((measured + 1))
  done

  # ---- devices that produced nothing ---------------------------------------
  # A device the run attached but that has no document refused to start (macrobenchmark's
  # LOW-BATTERY and other device-state checks abort its test) or never reached the measurement.
  # Name each one and fail the axis, but only their own cells: every phone that did measure has
  # already printed its `measured` line above, and an unattended runner attributes the outcome per
  # device from those lines. This is what stops one drained phone from discarding the whole run's data.
  local missing=0
  local missing_labels=""
  local model note
  local unexplained=0
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    model="$(bounded_probe adb -s "$s" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
    label="$(device_label_for "$s")"
    [ -f "$CURRENT/$label/$RESULT_FILE" ] && continue
    note="$(device_note "$model" "$s")"
    flag "$label: no $AXIS result — ${note:-the benchmark produced no document for this device}"
    missing=$((missing + 1))
    if [ -z "$note" ] || note_is_device_state "$note"; then unexplained=1; fi
    missing_labels="$missing_labels $label"
  done <<<"$ready"

  # ---- verdict -------------------------------------------------------------
  if [ "$missing" -gt 0 ]; then
    if [ "$unexplained" -eq 1 ]; then
      echo "${R}${B}x no $AXIS result from${missing_labels}${Z} — charge and unlock the device(s) and re-run"
    else
      echo "${R}${B}x no $AXIS result from${missing_labels}${Z} — see the flags above for each device's failure"
    fi
    return "$EXIT_FAIL"
  fi
  if [ -n "$HOOK_FAILED_LABELS" ]; then
    echo "${R}${B}x pre-run hook failed on${HOOK_FAILED_LABELS}${Z} — the other device(s) measured normally; fix the setup and re-run"
    return "$EXIT_FAIL"
  fi
  if [ -n "$SCENARIO" ]; then
    echo "${G}${B}✔ measured scenario $SCENARIO${Z} on $measured device(s) — the last full run's results are untouched — artifacts in $RUN_DIR/"
    return "$EXIT_PASS"
  fi
  if [ -n "$HOOK_SKIPPED_LABELS" ]; then
    echo "${Y}flagged${Z}: measured the $AXIS axis on $measured device(s) — see the flags above for what was skipped — artifacts in $OUT/"
    return "$EXIT_PASS"
  fi
  echo "${G}${B}✔ measured the $AXIS axis on $measured device(s)${Z} — artifacts in $OUT/"
  return "$EXIT_PASS"
}
