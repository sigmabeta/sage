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
#             before Gradle starts. Never for --help, --prepare, a usage error, no device or a device
#             attached over two transports: nothing is measured there.
#   called as `"$PRE_RUN_HOOK" <serial> <axis> <label> <out-dir>`, with the same four values in
#             ANDROID_SERIAL (so a bare `adb` in it addresses that phone), PERFBENCH_SERIAL,
#             PERFBENCH_AXIS, PERFBENCH_DEVICE_LABEL and PERFBENCH_OUT_DIR. <label> is the device label
#             the results use (<model>-<abi>); <out-dir> is the run's directory (build/perfbench-device/
#             <axis>/, or its scenario-<id>/ subdirectory), created for it, for the hook's own files.
#             stdin is /dev/null; stdout and stderr are shown. It runs in a subshell, so nothing it
#             sets reaches the run. A run on every device calls it for one device at a time, in attach
#             order. With --serial the hooks of different phones may overlap, so a hook must not run
#             Gradle or write a file another phone's hook uses: keep to <out-dir>, and do work that is
#             needed once (building or scanning a data set) before the phones start.
#   exit 0    the device is ready.
#   exit 3    skip this device: flagged, not a failure. The others are measured; if none is left the
#             run exits 3 and Gradle is never started.
#   other     the setup failed for this device: it is reported, and no result is kept for it. The
#             other devices are measured, then the run exits 1. If no device is left, Gradle is never
#             started and the run exits 1. AGP still runs the test on every attached phone (see
#             below), so a failed or skipped device's document is thrown away, not kept.
# An interrupted --serial run sends the hook and what it started SIGTERM, so that they can tidy up, and ends
# what is still running about 8 seconds after the interrupt.
# Two phones of one model share a result label; one cleared phone keeps that label's results.
#
# It runs the axis once on EVERY attached device: only that axis's test class (AGP fans out to all
# connected devices, in the reused Gradle daemon), and keeps each device's result document under
# build/perfbench-device/<axis>/current/<label>/results-<axis>.json. It measures and reports; it does
# not judge the numbers. Each device with a document gets one `<label>  measured` line.
#
# Before measuring a phone (in a plain run or with --serial), the script wakes and unlocks it, then
# removes what an interrupted earlier run left on it: a leftover macrobenchmark wrapper script or
# trace recording, its trace server, and the stale perfetto trace file
# /data/misc/perfetto-traces/trace_output.pb. Only the benchmark's own files are touched; the system
# traced services and unrelated traces are left alone. Both steps are best effort and never fail the
# run: each is given up on after 20 seconds, a phone that does not answer is named, and what was
# removed is printed.
#
# One phone at a time, without Gradle. The run above waits for the slowest phone. Two modes split it, so
# that phones can be measured independently of each other:
#   --prepare           builds the bundle (both APKs and how to launch them) into
#                       build/perfbench-device/bundle/, with the module's export<Variant>DeviceBundle
#                       task from `sage.android.benchmark`. It touches no phone, runs no hook, and is
#                       the same for every axis of a module. Prepare again after any change to the code:
#                       a phone is measured from the bundle as it is. Never while a --serial run is in
#                       progress: this replaces the bundle that run reads.
#   --serial <serial>   measures that one phone from the bundle, with adb alone. It installs and launches
#                       the tests as AGP's connected task does, never runs Gradle, ignores every other
#                       attached phone and runs the pre-run hook for this phone only. Runs for different
#                       phones may overlap: each writes only under its own
#                       build/perfbench-device/<axis>/devices/<serial>/ (characters outside
#                       [A-Za-z0-9._-] in the serial become '_'):
#                         results-<axis>.json    the phone's result document
#                         run.log                what the run did and what adb said
#                         instrumentation.txt    the raw `am instrument` output, which decides pass or fail
#                         logcat.txt             the phone's main and crash logs during the tests
#                         additional-output/     everything else the tests wrote (traces, messages)
#                       With --scenario they go to scenario-<id>/ in there. The hook's <out-dir> is the
#                       same directory. SIGTERM, SIGINT or SIGHUP stops the tests on the phone and
#                       uninstalls both apps before the script ends, within about 8 seconds: if adb
#                       stalls, the phone's next --serial run removes what was left.
# The output lines and exit codes are those of a run on every device; --serial exits 3 when its phone is
# not attached. A runner reads the next line, as text, to know that this file has both modes.
PERFBENCH_PER_DEVICE=1
#
# The device set of a plain run is deliberately NOT pinned to one serial: AGP's `--serial` option throws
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
PREPARE=0
SERIAL=""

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
  BUNDLE="$ROOT/build/perfbench-device/bundle"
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

# Calls the hook for one device (serial, label). Always run in a subshell: it exports into its shell.
call_pre_run_hook() {
  export ANDROID_SERIAL="$1" PERFBENCH_SERIAL="$1" PERFBENCH_AXIS="$AXIS" \
    PERFBENCH_DEVICE_LABEL="$2" PERFBENCH_OUT_DIR="$RUN_DIR"
  "$PRE_RUN_HOOK" "$1" "$AXIS" "$2" "$RUN_DIR"
}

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
    (call_pre_run_hook "$s" "$label") </dev/null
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
# subdirectory so it can never overwrite the full run's results or log. A --serial run does the same
# inside its phone's own directory.
set_run_dirs() {
  RUN_DIR="$OUT"
  [ -z "$SERIAL" ] || RUN_DIR="$OUT/devices/$(printf '%s' "$SERIAL" | tr -c 'A-Za-z0-9._-' '_')"
  [ -z "$SCENARIO" ] || RUN_DIR="$RUN_DIR/scenario-$SCENARIO"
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
  local model="$1" serial="${2:-}" dir note
  [ -n "$model" ] || return 0
  dir="$(find "$ADDITIONAL_OUT" -maxdepth 4 -type d -name "$model - *" 2>/dev/null | head -1)"
  if [ -n "$dir" ]; then
    note="$(message_file_note "$dir")"
    if [ -n "$note" ]; then
      printf '%s' "$note"
      return 0
    fi
  fi
  junit_failure_note "$model" "$serial"
}

# The reason in the first benchmark message file of a device's output directory ($1), or nothing.
message_file_note() {
  local file
  file="$(find "$1" -maxdepth 1 -name 'additionaltestoutput.benchmark.message_*' 2>/dev/null | head -1)"
  [ -n "$file" ] || return 0
  grep -m1 -E 'ERRORS \(not suppressed\)|low battery|Unable to|java\.lang\.' "$file" 2>/dev/null |
    tr -d '\r' | cut -c1-200
}

# The first failing test's "<test name>: <first line of its failure>" from the device's JUnit XML,
# "no test ran; the test APK may not have installed" for a file with zero tests, or nothing. The
# variant segment is not hard-coded. Several attached devices can share a model and so a file-name
# pattern; the XML's `device` property (the serial, ':' written as '_') tells them apart, and with
# more than one candidate and no match nothing is guessed.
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
  local note
  note="$(awk '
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
  ' "$file" 2>/dev/null | tr -d '\r' | cut -c1-200)"
  if [ -n "$note" ]; then
    printf '%s' "$note"
    return 0
  fi
  if ! grep -q '<testcase[ >]' "$file" 2>/dev/null; then
    printf '%s' "no test ran; the test APK may not have installed"
  fi
}

# Whether a device's note says the phone itself refused (battery, locked or sleeping screen), the
# only causes "charge and unlock" is the right advice for.
note_is_device_state() {
  printf '%s' "$1" | grep -qiE 'battery|unlock|locked|keyguard|lock screen'
}

# Whether "charge and unlock" is the advice for a phone with this note: it refused, or nothing is known.
needs_attention() { [ -z "$1" ] || note_is_device_state "$1"; }

# What a run measures, for its opening line.
measured_what() {
  printf 'the %s benchmark (%s)' "$AXIS" "${TEST_CLASS##*.}"
  [ -z "$SCENARIO" ] || printf ', scenario %s only,' "$SCENARIO"
}

# The line for a device (label) with a document (path). A runner reads it.
print_measured() {
  if [ -n "$SCENARIO" ]; then
    printf '    %-24s measured scenario %s → %s\n' "$1" "$SCENARIO" "$2"
  else
    printf '    %-24s %smeasured%s\n' "$1" "$G" "$Z"
  fi
}

# The line for a device (label) without one, and why (note, may be empty).
flag_no_result() { flag "$1: no $AXIS result — ${2:-the benchmark produced no document for this device}"; }

# The verdict when devices ($1, each label after a space) gave no result; $2 is 1 when one needs attention.
print_no_result() {
  if [ "$2" -eq 1 ]; then
    echo "${R}${B}x no $AXIS result from$1${Z} — charge and unlock the device(s) and re-run"
  else
    echo "${R}${B}x no $AXIS result from$1${Z} — see the flags above for each device's failure"
  fi
}

# The verdict when every device ($1 of them) gave a result.
print_success() {
  if [ -n "$SCENARIO" ]; then
    echo "${G}${B}✔ measured scenario $SCENARIO${Z} on $1 device(s) — the last full run's results are untouched — artifacts in $RUN_DIR/"
  else
    echo "${G}${B}✔ measured the $AXIS axis on $1 device(s)${Z} — artifacts in $RUN_DIR/"
  fi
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
  local bench_rc=0 f label
  local -a gradle_args
  # No serial is passed: AGP fans the benchmark task out to every attached device, which keeps the
  # reused Gradle daemon in play (see the header on why pinning a serial doesn't).
  echo "==> Running $(measured_what) on all devices"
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
# only inside the test is undone at the end. The benchmark never turns auto-rotate back on, but a UI test
# (:testing:uitest-harness) that has just ended can: the phone restores its own rotation a moment later, so the
# lock waits for that.
#
# </dev/null: `adb shell` would otherwise read the rest of the device list from a caller's loop, so only
# the first device was woken.
ready_phone() {
  local began=$SECONDS note
  adb -s "$1" shell svc power stayon true </dev/null >/dev/null 2>&1
  adb -s "$1" shell input keyevent KEYCODE_WAKEUP </dev/null >/dev/null 2>&1
  adb -s "$1" shell wm dismiss-keyguard </dev/null >/dev/null 2>&1
  # The harness's note is there until the restore is done. One that stays belongs to a test that still runs or to
  # a restore that never came, so the wait is short.
  while :; do
    note="$(adb -s "$1" shell settings get global sage_uitest_own_rotation </dev/null 2>/dev/null | tr -d '\r')"
    case "$note" in '' | null) break ;; esac
    if [ $((SECONDS - began)) -ge "$ROTATION_LIMIT" ]; then
      echo "${Y}warning:${Z} $1: a UI test's rotation is still to be restored — auto-rotate may come back on during the run"
      break
    fi
    sleep 0.5
  done
  adb -s "$1" shell settings put system accelerometer_rotation 0 </dev/null >/dev/null 2>&1
  adb -s "$1" shell settings put system user_rotation 0 </dev/null >/dev/null 2>&1
}

# The device shell command that ends one of the things Macrobenchmark runs in the shell, outside both apps: its
# helper scripts ("wrapper"; those of the test package $2, or any when it isn't known), its trace "recording" or
# its trace "server". SIGTERM makes perfetto flush for seconds before it ends, and the phone doesn't let the shell
# send it SIGKILL; SIGHUP ends it at once. The bracket keeps a pattern from matching the shell that carries it.
stop_command() {
  case "$1" in
    wrapper)
      if [ -n "${2:-}" ]; then echo "pkill -f '[/]media/$2/temporaryScript'"; else echo "pkill -f '[t]emporaryScript_'"; fi ;;
    recording) echo "pkill -HUP -f '[t]race_output.pb'" ;;
    server) echo "pkill -f '[t]race_processor_shell -D'" ;;
  esac
}

# Removes what an interrupted earlier run left on the phone $1 (label $2, test package $3; a run on every
# device knows only the phone, because Gradle picks the package): its macrobenchmark wrapper script, a trace
# recording still writing trace_output.pb, its trace server, and the stale perfetto trace file. Only the
# benchmark's own files are touched; the system traced services and unrelated traces are left alone. Best
# effort: a failure never fails the run, and whatever was removed is printed. stdin is /dev/null so an adb
# shell can't read the caller's device list.
clean_leftovers() {
  local serial="$1" label="${2:-}" package="${3:-}" items="" output token cmd
  for cmd in \
    "$(stop_command wrapper "$package") >/dev/null 2>&1 && echo wrapper" \
    "$(stop_command recording) >/dev/null 2>&1 && echo recording" \
    "$(stop_command server) >/dev/null 2>&1 && echo server" \
    "if [ -e /data/misc/perfetto-traces/trace_output.pb ]; then rm -f /data/misc/perfetto-traces/trace_output.pb >/dev/null 2>&1 && echo trace; fi"
  do
    output="$(bounded_probe adb -s "$serial" shell "$cmd" 2>/dev/null | tr -d '\r' || true)"
    while IFS= read -r token; do
      case "$token" in
        wrapper) token="leftover wrapper script" ;;
        recording) token="leftover trace recording" ;;
        server) token="leftover trace server" ;;
        trace) token="stale trace_output.pb" ;;
        *) continue ;;
      esac
      items="${items:+$items, }$token"
    done <<<"$output"
  done
  [ -n "$items" ] || return 0
  [ -n "$label" ] || label="$(device_label_for "$serial")"
  printf '==> Cleaned up leftovers on %s (%s): %s\n' "$label" "$serial" "$items"
}

# ---- one phone at a time, without Gradle: --prepare and --serial -----------

# Builds the bundle a --serial run measures from. The export task sits beside BENCHMARK_TASK and is named
# after the same variant: :benchmark:connectedBenchmarkAndroidTest -> :benchmark:exportBenchmarkDeviceBundle.
prepare_bundle() {
  local task="${BENCHMARK_TASK##*:}" variant rc=0
  case "$task" in
    connected?*AndroidTest) variant="${task#connected}"; variant="${variant%AndroidTest}" ;;
    *) usage "device-common.sh: --prepare needs a BENCHMARK_TASK named connected<Variant>AndroidTest (was '$BENCHMARK_TASK')" ;;
  esac
  task="${BENCHMARK_TASK%"$task"}export${variant}DeviceBundle"
  echo "==> Building the device bundle ($task)"
  # Removed first, so a build that fails leaves nothing a --serial run could mistake for this code.
  rm -rf "$BUNDLE"
  ./gradlew --console=plain "$task" --into "$BUNDLE" || rc=$?
  if [ "$rc" -ne 0 ] || [ ! -f "$BUNDLE/bundle.json" ]; then
    echo "${R}${B}x the device bundle was not built${Z} (Gradle exited $rc)"
    return "$EXIT_FAIL"
  fi
  echo "${G}${B}✔ prepared the device bundle${Z} — measure a phone from it with --serial <serial> — artifacts in $BUNDLE/"
}

# A field of the bundle's description.
bundle_field() { jq -r ".$1" "$BUNDLE/bundle.json"; }

# Prints a line and keeps it in the run's log.
say() { printf '%s\n' "$*" | tee -a "$RUN_DIR/run.log"; }

# One adb command on this run's phone, logged with its output. It runs in the background and is waited for,
# because bash handles a signal during `wait` at once but only after a foreground command has ended.
#
# `wait` can also return while adb still runs, with a signal's status: bash remembers a signal that came in a command
# substitution just after a `wait`, and the next `wait`, the cleanup's first, returns for it. So it waits again until
# adb has ended; otherwise the cleanup's next command would overtake this one. When a signal comes during the wait,
# its trap still runs at once, and ends the script.
on_phone() {
  local pid rc=0
  printf '+ adb %s\n' "$*" >>"$RUN_DIR/run.log"
  adb -s "$SERIAL" "$@" </dev/null >>"$RUN_DIR/run.log" 2>&1 &
  pid=$!
  wait "$pid" || rc=$?
  while [ "$rc" -gt 128 ] && kill -0 "$pid" 2>/dev/null; do
    rc=0
    wait "$pid" || rc=$?
  done
  return "$rc"
}

# What adb said last about the command on_phone ran last, for a reason.
phone_error() {
  awk '/^\+ adb /{ last = ""; next } /[^ \t\r]/{ last = $0 } END { print (last == "" ? "adb gave no reason" : last) }' "$RUN_DIR/run.log" | tr -d '\r' | cut -c1-200
}

# Runs a command that asks the phone something and puts what it printed in ANSWER: nothing when the phone
# doesn't answer within PHONE_LIMIT.
answer_of() { "$@" </dev/null >"$RUN_DIR/.answer" 2>/dev/null; }
ask() {
  local rc=0
  within "$PHONE_LIMIT" answer_of "$@" || rc=$?
  ANSWER="$(tr -d '\r' <"$RUN_DIR/.answer")"
  rm -f "$RUN_DIR/.answer"
  return "$rc"
}

phone_property() { bounded_probe adb -s "$SERIAL" shell getprop "$1" 2>/dev/null | tr -d '\r'; }

# Stops both apps, the tests first.
stop_apps() {
  on_phone shell am force-stop "$TEST_PACKAGE"
  on_phone shell am force-stop "$APP_PACKAGE"
}

# Ends tests that were cut short. What Macrobenchmark runs in the shell outlives both apps: a trace left recording
# would disturb whatever is measured next, and an old server would keep the port the next one needs. The scripts
# get their signal first, so that none starts perfetto later; a shell acts on it once its child has ended.
stop_tests() {
  stop_apps
  on_phone shell "$(stop_command wrapper "$TEST_PACKAGE")"
  on_phone shell "$(stop_command recording)"
  on_phone shell "$(stop_command server)"
}

# Removes both apps, as AGP does after its tests.
remove_apps() {
  on_phone uninstall "$APP_PACKAGE"
  on_phone uninstall "$TEST_PACKAGE"
}

# Stops (SIGSTOP) each process given and everything under it, and prints their ids. A parent is stopped before
# its children are listed, so it can't start another one in between, but printed after them, for terminate_stopped. Keep
# both in step with verify__stop_tree and verify__terminate_stopped in SAGE's scripts/verify.sh; this file is also used
# on its own, so they can't share them.
stop_tree() {
  local pid
  for pid; do
    kill -STOP "$pid" 2>/dev/null || continue
    stop_tree $(pgrep -P "$pid")
    echo "$pid"
  done
}

# Sends SIGTERM to each process given, in the order stop_tree printed them, and lets it go on. One at a time, children
# first: when the leader of a process group dies while something in the group is still stopped, the kernel sends the
# whole group SIGHUP, and a hook would die of that before it has tidied up. The leader must not have its SIGTERM
# earlier either, because on macOS a stopped process dies of it at once.
terminate_stopped() {
  local pid
  for pid; do
    kill -TERM "$pid"
    kill -CONT "$pid"
  done 2>/dev/null
}

# Runs a command for at most $1 seconds, then kills it with everything it started; fails only then. It runs in the
# background, as in on_phone, so that it doesn't hold up a signal.
within() {
  local limit="$1" began=$SECONDS pid
  shift
  "$@" &
  pid=$!
  while kill -0 "$pid" 2>/dev/null; do
    if [ $((SECONDS - began)) -ge "$limit" ]; then
      # SIGKILL, because what interrupt_serial starts ignores the signals it ignores.
      kill -KILL $(stop_tree "$pid") 2>/dev/null
      wait "$pid" 2>/dev/null
      return 1
    fi
    sleep 0.1
  done
}

# How long, in seconds, a question to the phone or the cleanup after a run may take before it is given up on.
# The script's own tests override these timings so their timeout cases don't wait them out for real; unset,
# they are the values a phone needs.
PHONE_LIMIT="${SAGE_DEVICE_TEST_PHONE_LIMIT:-20}"
# How long a phone gets, in seconds, to restore the rotation after a UI test. Well below PHONE_LIMIT.
ROTATION_LIMIT="${SAGE_DEVICE_TEST_ROTATION_LIMIT:-5}"
# The same for the cleanup of an interrupted run. Callers give a script about 10 before they kill it.
INTERRUPT_LIMIT="${SAGE_DEVICE_TEST_INTERRUPT_LIMIT:-8}"
# How often a running test is checked for started-test lines, and how long logcat gets to deliver its last
# lines after the pull. Same test-only overrides.
POLL_INTERVAL="${SAGE_DEVICE_TEST_POLL_INTERVAL:-2}"
LOGCAT_SETTLE="${SAGE_DEVICE_TEST_LOGCAT_SETTLE:-1}"

# Leaves the phone without this run's apps; $1 is not empty when the tests were cut short or failed. Those may
# have left their tracing running, and uninstalling the apps doesn't end it.
clean_phone() {
  [ -z "$1" ] || stop_tests
  [ "$PHONE_SDK" -lt 35 ] || on_phone shell am clear-debug-app
  remove_apps
}

# SIGTERM, SIGINT or SIGHUP during a --serial run: ends this script's adb children and the tests on the
# phone, then dies of the same signal, so the caller sees an interrupted run and not a failed one. An adb or a hook
# that stalls is given up on after INTERRUPT_LIMIT; the phone's next --serial run cleans up what was left.
interrupt_serial() {
  local processes this_shell began=$SECONDS
  # The trap may have come during an `IFS= read`; the lists of processes below are split into words.
  local IFS=$' \t\n'
  trap '' TERM INT HUP
  # A signal that arrives while bash forks can be pending in the copy too (a command substitution, a background
  # command), and the copy then runs this trap. The script has the signal as well, so the copy only ends: otherwise
  # both clean the phone, and the script starts only when the copy is done. BASHPID would name the copy, but bash 3.2
  # has none. Keep in step with verify__this_shell and its caller in SAGE's scripts/verify.sh.
  this_shell="$(exec sh -c 'echo "$PPID"')"
  if [ -n "$this_shell" ] && [ "$this_shell" != "$$" ]; then exit "$((128 + $(kill -l "$1")))"; fi
  say "==> Interrupted (SIG$1): stopping the tests on $SERIAL"
  processes="$(stop_tree $(jobs -pr))"
  # SIGTERM first, so that a hook can tidy up.
  terminate_stopped $processes
  within "$INTERRUPT_LIMIT" clean_phone interrupted ||
    say "==> $SERIAL did not answer in time: its next --serial run removes what is left on it"
  # The cleanup can be done long before a hook has tidied up: the hook, and what it started, gets the rest of the limit.
  while [ -n "$HOOK_GROUP" ] && kill -0 -- "-$HOOK_GROUP" 2>/dev/null && [ $((SECONDS - began)) -lt "$INTERRUPT_LIMIT" ]; do
    sleep 0.1
  done
  # Listed again, for what a hook started when it got SIGTERM. If the hook has ended, its children have another
  # parent, but still its process group; only a process that also left that group is missed.
  kill -KILL $processes $(stop_tree $processes) 2>/dev/null
  [ -z "$HOOK_GROUP" ] || kill -KILL -- "-$HOOK_GROUP" 2>/dev/null
  rm -f "$RUN_DIR/.answer"
  trap - "$1"
  kill -s "$1" $$
  exit "$EXIT_FAIL"
}

# The phone's ABIs, comma-separated, or nothing when it doesn't answer. Like AGP, it asks for the full list, which
# names the 32-bit ones of a 64-bit phone too, and for the two older properties only when there is no list.
phone_abis() {
  local abis
  abis="$(phone_property ro.product.cpu.abilist)" || return
  [ -n "$abis" ] || abis="$(phone_property ro.product.cpu.abi),$(phone_property ro.product.cpu.abi2)"
  [ "$abis" = , ] || printf '%s' "$abis"
}

# The app APK AGP would install on this phone: of those whose ABI it supports, the highest version code,
# then its first ABI's own APK, then the universal one. $1 is what phone_abis printed.
app_apk_for_phone() {
  jq -r --arg abis "$1" '
    ($abis | split(",") | map(select(length > 0))) as $phone
    | [ .appApks[]
        | . + {order: (if .abi == null then 0.5 else .abi as $abi | $phone | index($abi) end)}
        | select(.order != null) ]
    | if length == 0 then empty else max_by([.versionCode, -.order]).file end
  ' "$BUNDLE/bundle.json"
}

# Installs one APK with the flags AGP uses. $1 is the APK; the rest are flags of its own.
install_apk() {
  local apk="$1" option
  shift
  local -a args=(install)
  [ "$PHONE_SDK" -lt 34 ] || args+=(--bypass-low-target-sdk-block)
  args+=(-t "$@")
  [ -z "$PHONE_USER" ] || args+=(--user "$PHONE_USER")
  while IFS= read -r option; do
    [ -z "$option" ] || args+=("$option")
  done <<<"$(jq -r '.installOptions[]' "$BUNDLE/bundle.json")"
  say "==> Installing ${apk##*/}"
  on_phone "${args[@]}" "$apk" && return 0
  PHONE_NOTE="could not install ${apk##*/}: $(phone_error)"
  return 1
}

# The device shell command that runs the axis: the module's own runner arguments, then this run's. A value is
# quoted only when the phone's shell needs it, as AGP does.
instrument_command() {
  jq -r --arg class "$TEST_CLASS" --arg iterations "$ITERATIONS" --arg scenario "$SCENARIO" --arg out "$1" \
    --arg iterations_name "$ARG_ITERATIONS" --arg scenario_name "$ARG_SCENARIO" '
    .runnerArguments
      + {"class": $class, ($iterations_name): $iterations}
      + (if $scenario == "" then {} else {($scenario_name): $scenario} end)
      + {"additionalTestOutputDir": $out}
    | to_entries
    | map("-e \(.key) \(.value | if test("^[A-Za-z0-9._/:=@+,-]+$") then . else @sh end) ") | add
  ' "$BUNDLE/bundle.json" | sed "s#^#am instrument -r -w #; s#\$#$TEST_PACKAGE/$(bundle_field runner)#"
}

# Installs both apps, runs the axis and brings back what it wrote, step by step as AGP's connected task
# does. It returns nothing: what happened is in instrumentation.txt, additional-output/, PHONE_NOTE (why the
# tests were not started) and PULL_NOTE (why what they wrote was not all brought back).
run_tests_on_phone() {
  local target phone_out command apk pid logcat_pid shown=0 name
  target="$(bundle_field instrumentationTarget)"
  # The one shared-storage folder both the shell and an app can write from Android 10 on.
  phone_out="$(jq -r '.runnerArguments.additionalTestOutputDir // empty' "$BUNDLE/bundle.json")"
  if [ -z "$phone_out" ]; then
    phone_out="/sdcard/Android/media/$target/additional_test_output"
    [ "$PHONE_SDK" -ge 29 ] || phone_out="/sdcard/Android/data/$target/files/test_data"
  fi

  [ "$PHONE_SDK" -lt 33 ] || on_phone shell settings put global verifier_verify_adb_installs 0
  [ "$PHONE_SDK" -lt 35 ] || on_phone shell am set-debug-app "$target"
  ask phone_abis
  if [ -z "$ANSWER" ]; then
    PHONE_NOTE="cannot read the phone's ABI list"
    return
  fi
  apk="$(app_apk_for_phone "$ANSWER")"
  if [ -z "$apk" ]; then
    PHONE_NOTE="the app has no APK for this phone's ABI"
    return
  fi
  install_apk "$BUNDLE/$apk" || return
  install_apk "$BUNDLE/$(bundle_field testApk)" -g || return
  # Output left from an earlier run would be pulled as this one's.
  if ! on_phone shell rm -rf "$phone_out"; then
    PHONE_NOTE="could not remove the old output on the phone: $(phone_error)"
    return
  fi
  if ! on_phone shell mkdir -p "$phone_out"; then
    PHONE_NOTE="could not make the output folder on the phone: $(phone_error)"
    return
  fi

  ask bounded_probe adb -s "$SERIAL" shell date +%m-%d\\ %H:%M:%S.000
  adb -s "$SERIAL" logcat -v threadtime -b main -b crash -T "$ANSWER" </dev/null >"$RUN_DIR/logcat.txt" 2>>"$RUN_DIR/run.log" &
  logcat_pid=$!

  command="$(instrument_command "$phone_out")"
  printf '+ adb shell %s\n' "$command" >>"$RUN_DIR/run.log"
  adb -s "$SERIAL" shell "$command" </dev/null >"$RUN_DIR/instrumentation.txt" 2>>"$RUN_DIR/run.log" &
  pid=$!
  # Name each test as it starts: an axis can take long, and a caller may take silence for a hang.
  while kill -0 "$pid" 2>/dev/null; do
    sleep "$POLL_INTERVAL" &
    wait $!
    while IFS= read -r name; do
      [ -n "$name" ] || continue
      say "    started $name"
      shown=$((shown + 1))
    done <<<"$(awk -v shown="$shown" '
      sub(/^INSTRUMENTATION_STATUS: test=/, "") { name = $0 }
      /^INSTRUMENTATION_STATUS_CODE: 1\r?$/ && ++started > shown { sub(/\r$/, "", name); print name }
    ' "$RUN_DIR/instrumentation.txt")"
  done
  wait "$pid"

  on_phone pull "$phone_out" "$RUN_DIR/additional-output" ||
    PULL_NOTE="could not pull the tests' output from the phone: $(phone_error)"
  # Let the last log lines arrive before the reader goes.
  sleep "$LOGCAT_SETTLE" &
  wait $!
  kill "$logcat_pid" 2>/dev/null
  wait "$logcat_pid" 2>/dev/null
}

# Reads `am instrument -r` output ($1) the way AGP's parser does and prints why the run failed, or nothing
# when it passed: "<test name>: <first line of its failure>", the text the JUnit XML of a run on every device
# gives, then what ended the run early, if anything did. adb's exit code says neither. The message a
# benchmark reports for each test goes to a file in $2, named as AGP names it.
instrumentation_note() {
  awk -v out="$2" '
    function first_line(text) { sub(/\n.*/, "", text); return substr(text, 1, 200) }
    function trim(text) { gsub(/^[ \t]+|[ \t]+$/, "", text); return text }
    function store() {
      if (kind == "status") {
        if (key == "class") class = trim(value)
        else if (key == "test") test = trim(value)
        else if (key == "stack") stack = value
        else if (key == "numtests") count = value + 0
        else if (key == "Error") error = value
        else if (key ~ /^android\.studio\.(v[23])?display\.benchmark$/ && key >= message_key) {
          message_key = key; message = value
        }
      } else if (kind == "result") result[key] = value
      kind = ""
    }
    function next_test() {
      class = test = stack = error = message = message_key = started_class = started_test = ""; count = 0
    }
    function end_test(code,   name, file) {
      completed++; running = 0
      if (test == "") test = started_test
      if (class == "") class = started_class
      if (code != 0 && code != -3 && code != -4 && failure == "")
        failure = test ": " (stack ~ /[^ \t\n]/ ? first_line(stack) : "Test failed with status " code)
      if (message ~ /[^ \t\n]/) {
        gsub(/\nbenchmark:( )?/, "\n", message); sub(/^benchmark:( )?/, "", message)
        name = class "." test
        gsub(/[^A-Za-z0-9._-]/, "_", name)
        file = out "/additionaltestoutput.benchmark.message_" name ".txt"
        printf "%s", message >file
        close(file)
      }
    }
    function end_run(cause) {
      if (ended) return
      ended = 1
      if (cause == "" && result["shortMsg"] != "") cause = "Instrumentation run failed due to " result["shortMsg"]
      if (cause == "" && !reported && !finished) cause = "No test results"
      if (cause == "" && expected > completed)
        cause = "Expected " expected " tests, received " (completed + 0)
      if (cause == "" && result["stream"] ~ /Fatal exception when running tests/) cause = trim_stream(result["stream"])
      if (cause != "" && on_error != "") cause = first_line(cause) ". " on_error
      if (cause == "" && !reported && result["stream"] ~ /Test instrumentation process crashed/)
        cause = trim_stream(result["stream"])
      if (running) end_test(-1)
      if (cause != "") run_failure = "Test run failed to complete. " first_line(cause)
    }
    function trim_stream(text) { gsub(/^[ \t\n]+/, "", text); return text }
    function status_code(code,   cause) {
      if ((class == "" || test == "") && error == "") return
      if (!reported) { reported = 1; expected = count }
      if (code == 2) return
      if (code == 1) {
        running = 1; started_class = class; started_test = test; class = test = ""
        return
      }
      if (running) end_test(code)
      cause = error
      next_test()
      if (cause != "") end_run(cause)
    }
    function start_value(name, prefix_length,   at) {
      at = index(substr($0, prefix_length + 1), "=")
      if (!at) return
      kind = name
      key = trim(substr($0, prefix_length + 1, at - 1))
      value = substr($0, prefix_length + at + 1)
    }
    { sub(/\r$/, "") }
    /^INSTRUMENTATION_/ || /^onError: / { store() }
    /^INSTRUMENTATION_STATUS: / { start_value("status", 24); next }
    /^INSTRUMENTATION_STATUS_CODE: / { status_code(substr($0, 30) + 0); next }
    /^INSTRUMENTATION_FAILED: / { end_run(""); next }
    /^onError: / { on_error = trim($0); next }
    /^INSTRUMENTATION_ABORTED: / { if (on_error == "") on_error = trim(substr($0, 26)); next }
    /^INSTRUMENTATION_CODE: / { finished = 1; end_run(""); next }
    /^INSTRUMENTATION_RESULT: / { start_value("result", 24); next }
    kind != "" { value = value "\n" $0 }
    END {
      store(); end_run("")
      if (failure != "" && run_failure != "") print failure " (" run_failure ")"
      else if (failure != "") print failure
      else if (run_failure != "") print "testRunFailed: " run_failure
    }
  ' "$1"
}

# Whether $1 is a result document: one JSON object with something in it. A pull cut short leaves half a file.
is_document() { jq -es 'length == 1 and (.[0] | type == "object" and length > 0)' "$1" >/dev/null 2>&1; }

# Measures the one phone $SERIAL from the bundle. Its lines, verdicts and exit codes are those of a run on
# every device with just this phone attached.
measure_serial() {
  local label state document bad_document="" note="" rc=0
  [ -f "$BUNDLE/bundle.json" ] ||
    usage "--serial measures from a prepared bundle and there is none: run scripts/benchmark/device-$AXIS.sh --prepare first"
  mkdir -p "$RUN_DIR" || die "cannot make the phone's folder $RUN_DIR"
  APP_PACKAGE="$(bundle_field appPackage)"
  TEST_PACKAGE="$(bundle_field testPackage)"
  PHONE_NOTE=""
  PULL_NOTE=""
  PHONE_SDK=0
  HOOK_GROUP=""
  # Before the first adb call: a script that dies of a signal by default leaves its adb behind.
  trap 'interrupt_serial TERM' TERM
  trap 'interrupt_serial INT' INT
  trap 'interrupt_serial HUP' HUP

  ask bounded_probe adb -s "$SERIAL" get-state
  [ "$ANSWER" = "device" ] ||
    skip "$SERIAL is not attached (adb state: ${ANSWER:-none}) — attach it (or fix adb authorization) and re-run"

  rm -rf "$RUN_DIR/$RESULT_FILE" "$RUN_DIR/run.log" "$RUN_DIR/instrumentation.txt" "$RUN_DIR/logcat.txt" \
    "$RUN_DIR/additional-output" || die "cannot remove the last run's files in $RUN_DIR"
  ask phone_property ro.build.version.sdk
  case "$ANSWER" in '' | *[!0-9]*) die "$SERIAL: cannot read its API level" ;; esac
  PHONE_SDK="$ANSWER"
  ask bounded_probe adb -s "$SERIAL" shell am get-current-user
  case "$ANSWER" in *[!0-9]*) PHONE_USER="" ;; *) PHONE_USER="$ANSWER" ;; esac
  ask device_label_for "$SERIAL"
  label="$ANSWER"
  # The label is <model>-<abi>: an empty half is a question the phone didn't answer.
  case "$label" in
    -*) die "$SERIAL: cannot read its model" ;;
    *-) die "$SERIAL: cannot read its ABI" ;;
  esac
  say "${B}On-device $AXIS benchmark${Z} — 1 device(s): $SERIAL"

  within "$PHONE_LIMIT" ready_phone "$SERIAL" &
  wait $! ||
    say "${Y}warning:${Z} $label did not answer in time while being made ready"
  # AGP removes both apps when its tests end, so its next run is a fresh install. A run that was killed
  # leaves them, perhaps still running: an update would keep the old app's data and compiled code. They are
  # stopped first, so that they start nothing more once the leftovers are gone.
  stop_apps
  ask clean_leftovers "$SERIAL" "$label" "$TEST_PACKAGE" ||
    say "${Y}warning:${Z} $label did not answer in time while cleaning up leftovers"
  [ -z "$ANSWER" ] || say "$ANSWER"
  remove_apps

  if [ -n "$PRE_RUN_HOOK" ]; then
    say "==> Pre-run hook for $label ($SERIAL)"
    # Job control gives the hook a process group of its own, so that an interrupt can end all of it.
    set -m
    (call_pre_run_hook "$SERIAL" "$label") </dev/null &
    HOOK_GROUP=$!
    set +m
    wait "$HOOK_GROUP" || rc=$?
    HOOK_GROUP=""
    case "$rc" in
      0) ;;
      "$EXIT_SKIP")
        trap - TERM INT HUP
        flag "$label: skipped by the pre-run hook (exit $rc) — nothing is measured for it ($SERIAL)"
        skip "the pre-run hook skipped every device ($label)"
        ;;
      *)
        trap - TERM INT HUP
        flag "$label: pre-run hook failed (exit $rc) — nothing is measured for it ($SERIAL)"
        echo "${R}${B}x the pre-run hook failed on $label${Z} — no device was left to measure"
        return "$EXIT_FAIL"
        ;;
    esac
  fi

  say "==> Running $(measured_what) on $SERIAL"
  run_tests_on_phone
  mkdir -p "$RUN_DIR/additional-output"
  if [ -f "$RUN_DIR/instrumentation.txt" ]; then
    note="$(instrumentation_note "$RUN_DIR/instrumentation.txt" "$RUN_DIR/additional-output")"
    if [ -n "$note" ]; then
      ask bounded_probe adb -s "$SERIAL" get-state
      [ "$ANSWER" = "device" ] || note="$note — the phone is no longer attached"
    fi
  fi
  within "$PHONE_LIMIT" clean_phone "$note" ||
    say "${Y}warning:${Z} $label did not answer in time: its next --serial run removes what is left on it"
  trap - TERM INT HUP

  document="$(find "$RUN_DIR/additional-output" -name "$RESULT_FILE" -type f 2>/dev/null | sort | tail -1)"
  if [ -n "$document" ] && ! is_document "$document"; then
    bad_document="the tests' result document is empty or not valid JSON"
    document=""
  fi
  if [ -n "$document" ]; then
    [ -z "$PULL_NOTE" ] || say "${Y}warning:${Z} not everything $label wrote was brought back — keeping the result: $PULL_NOTE"
    [ -z "$note" ] || say "${Y}warning:${Z} the tests failed on $label — keeping the result they produced: $note"
    cp "$document" "$RUN_DIR/$RESULT_FILE"
    print_measured "$label" "$RUN_DIR/$RESULT_FILE"
    print_success 1
    return "$EXIT_PASS"
  fi
  state="$(message_file_note "$RUN_DIR/additional-output")"
  note="${state:-${note:-$PHONE_NOTE}}"
  [ -z "$bad_document" ] || note="${note:+$note — }$bad_document"
  [ -z "$PULL_NOTE" ] || note="${note:+$note — }$PULL_NOTE"
  flag_no_result "$label" "$note"
  print_no_result " $label" "$(needs_attention "$note" && echo 1 || echo 0)"
  return "$EXIT_FAIL"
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
  --prepare            build what --serial needs, once for every axis; touches no phone
  --serial <serial>    measure only this phone, from the prepared bundle and without Gradle; runs for
                       different phones may overlap

Artifacts: build/perfbench-device/$AXIS/ (current/<device>/$RESULT_FILE and last-run.log).
A single-scenario run writes build/perfbench-device/$AXIS/scenario-<id>/ instead.
A --serial run writes build/perfbench-device/$AXIS/devices/<serial>/ only.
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
      --prepare) PREPARE=1 ;;
      --serial) [ $# -ge 2 ] && [ -n "$2" ] || usage "--serial needs a value"; SERIAL="$2"; shift ;;
      --serial=*) SERIAL="${1#--serial=}"; [ -n "$SERIAL" ] || usage "--serial needs a value" ;;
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
  if [ "$PREPARE" -eq 1 ]; then
    [ -z "$SERIAL" ] || usage "--prepare and --serial are separate steps: run --prepare once, then --serial $SERIAL"
    prepare_bundle
    return
  fi
  set_run_dirs

  command -v adb >/dev/null || die "adb not found on PATH"
  command -v jq >/dev/null || die "jq not found on PATH (needed to read the result documents)"
  if [ -n "$SERIAL" ]; then
    measure_serial
    return
  fi

  # ---- the device set ------------------------------------------------------
  # Run on everything attached. But one phone can be attached over two transports at once (mDNS and
  # IP); AGP would then run two sessions on it and collide. Group the online serials by hardware
  # serial (ro.serialno) and skip if any device appears twice.
  #
  # Plain newline-separated strings rather than arrays: macOS bash 3.2 errors on `${#empty[@]}` under
  # `set -u`, and this script is also run on macOS.
  local online
  # adb separates the serial from its state with a tab, and a serial may contain a space (an mDNS
  # name already taken gains a " (2)" suffix): split on the tab, not on any whitespace.
  online="$(adb devices | awk -F '\t' 'NR > 1 { sub(/\r$/, "", $2) } $2 == "device" { print $1 }')"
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

  # Comma-separated, so a serial with a space stays one entry in the printed list.
  local listed
  listed="$(printf '%s\n' "$online" | awk 'NR > 1 { printf ", " } { printf "%s", $0 }')"
  echo "${B}On-device $AXIS benchmark${Z} — $device_count device(s): $listed"

  local s cleanup
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    within "$PHONE_LIMIT" ready_phone "$s" ||
      flag "$s did not answer in time while being made ready"
    if cleanup="$(within "$PHONE_LIMIT" clean_leftovers "$s")"; then
      [ -z "$cleanup" ] || echo "$cleanup"
    else
      flag "$s did not answer in time while cleaning up leftovers"
    fi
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
    print_measured "$label" "$CURRENT/$label/$RESULT_FILE"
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
    flag_no_result "$label" "$note"
    missing=$((missing + 1))
    if needs_attention "$note"; then unexplained=1; fi
    missing_labels="$missing_labels $label"
  done <<<"$ready"

  # ---- verdict -------------------------------------------------------------
  if [ "$missing" -gt 0 ]; then
    print_no_result "$missing_labels" "$unexplained"
    return "$EXIT_FAIL"
  fi
  if [ -n "$HOOK_FAILED_LABELS" ]; then
    echo "${R}${B}x pre-run hook failed on${HOOK_FAILED_LABELS}${Z} — the other device(s) measured normally; fix the setup and re-run"
    return "$EXIT_FAIL"
  fi
  if [ -z "$SCENARIO" ] && [ -n "$HOOK_SKIPPED_LABELS" ]; then
    echo "${Y}flagged${Z}: measured the $AXIS axis on $measured device(s) — see the flags above for what was skipped — artifacts in $OUT/"
    return "$EXIT_PASS"
  fi
  print_success "$measured"
  return "$EXIT_PASS"
}
