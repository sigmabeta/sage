#!/usr/bin/env bash
#
# device-common.sh — the shared engine behind an app's per-axis on-device benchmark scripts
# (<app>/scripts/benchmark/device-<axis>.sh). Sourced, never run directly.
#
# A wrapper sets the variables below and calls `benchmark_device_main "$@"`:
#
#   required
#     ROOT                  the app's root directory (the Gradle root). Set by the wrapper from ITS OWN
#                           location: this file lives in the SAGE checkout and cannot know the app.
#     AXIS                  the perfbench axis id ("ui", "startup", ...)
#     TEST_CLASS            the fully-qualified instrumentation test class that measures the axis
#     BENCHMARK_TASK        the Gradle task that runs instrumentation tests on every device
#                           (e.g. ":benchmark:connectedBenchmarkAndroidTest")
#     ADDITIONAL_OUT        the directory AGP writes the tests' additional output to (where the
#                           axis's result document lands); absolute, or relative to ROOT
#   optional
#     CLI_TASK              the Gradle task running the perfbench CLI
#                           (default ":sage:testing:perfbench:run")
#     BASELINE_ENV_VAR      NAME of the environment variable that overrides the baseline root
#                           (default "SAGE_PERFBENCH_BASELINE"); the baseline root defaults to
#                           $ROOT/build/perfbench-baseline/device
#     PRE_RUN_HOOK          a command run once per device before its first measurement (see below):
#                           a function the wrapper defines, or the path of an executable. A relative
#                           path, a bare file name included, is read from ROOT; a bare name that is
#                           not there is looked up on PATH. Unset: no hook, and the run is unchanged.
#
# Pre-run hook: per-device setup that belongs to the app, such as pushing a data set onto the phone.
#   when      once per device per run (not per --record pass; a --scenario run included), after the
#             wake/lock commands and before Gradle starts. Never for --help, a usage error, no device
#             or a device attached over two transports: nothing is measured there.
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
#   other     the setup failed for this device: it is reported, and nothing is recorded or compared for
#             it. The other devices are measured, then the run exits 1. If no device is left, Gradle is
#             never started and the run exits 1. AGP still runs the test on every attached phone (see
#             below), so a failed or skipped device's document is thrown away, not kept.
# Two phones of one model share a result label; one cleared phone keeps that label's results.
#
# It runs the axis on EVERY attached device: only that axis's test class (AGP fans out to all
# connected devices, in the reused Gradle daemon), then diffs each device's result against that
# device's locally-recorded baseline with `perfbench diff --json` (ratio = baseline ÷ current;
# below the threshold — default 0.95 — is a regression).
#
# The device set is deliberately NOT pinned to one serial: AGP's `--serial` option throws
# UnsupportedOperationException on AGP 9, and the ANDROID_SERIAL environment is read at
# configuration time, so a reused Gradle daemon can never see a newly exported value. Fan-out needs
# neither. (A device attached over two transports — e.g. mDNS and IP — would be run twice and
# collide, so that is detected and the run is skipped with a flag.)
#
# Exit codes, shared by every axis script:
#   0  passed — or the baseline was (re)recorded — or a single Scenario was measured
#   1  failed — the test run failed, or an axis regressed past the threshold
#   2  usage error (bad option, missing wrapper variable)
#   3  skipped — no device, or a device attached over two transports; a FLAG, not a failure
#
# The baseline is *local* and never committed; the first run (or `--record`) writes it. It is keyed
# by each device's hardware identity (model + ABI), so a new device records a fresh baseline rather
# than gating one device's numbers against another's. `--record` measures several passes (default
# 3) and records, per scenario, the pass with the median gate metric (`perfbench baseline`); the
# passes are kept under <baseline>/records/. A first run with no baseline records its single pass,
# flagged as such.
#
# A single Scenario (`--scenario <id>`) is measured alone, for quick feedback while working on one
# surface. A Baseline holds EVERY scenario, so comparing a one-scenario run with it would be refused
# as scenario drift. Such a run therefore never compares and never records: it writes under
# <out>/scenario-<id>/ only, and leaves the Baseline, <out>/current/ and every diff-<axis>.json
# from the last full run untouched. It says so in its output.
#
# Instrumentation arguments passed to the test class (the library reads them; wire them in the app's
# benchmark module through `androidx.test.platform.app.InstrumentationRegistry`):
#   net.sigmabeta.sage.perfbench.iterations   measured iterations per scenario (always passed; default 5)
#   net.sigmabeta.sage.perfbench.scenario     a scenario id; present only for a single-Scenario run.
#                                             Absent means every scenario of the axis.
# Both are passed as `-Pandroid.testInstrumentationRunnerArguments.<name>=<value>`.
set -uo pipefail

EXIT_PASS=0
EXIT_FAIL=1
EXIT_USAGE=2
EXIT_SKIP=3

DEFAULT_CLI_TASK=":sage:testing:perfbench:run"
DEFAULT_BASELINE_ENV_VAR="SAGE_PERFBENCH_BASELINE"
ARG_ITERATIONS="net.sigmabeta.sage.perfbench.iterations"
ARG_SCENARIO="net.sigmabeta.sage.perfbench.scenario"

THRESHOLD="0.95"
RECORD=0
RECORD_RUNS=3
ITERATIONS=5
SCENARIO=""

if [ -t 1 ]; then R=$'\e[31m'; G=$'\e[32m'; Y=$'\e[33m'; B=$'\e[1m'; Z=$'\e[0m'; else R= G= Y= B= Z=; fi

die() { echo "${R}error:${Z} $*" >&2; exit "$EXIT_FAIL"; }
usage() { echo "${R}error:${Z} $*" >&2; exit "$EXIT_USAGE"; }
flag() { echo "${Y}flag:${Z} $*" >&2; }
skip() { flag "$1"; exit "$EXIT_SKIP"; }

# Absolute-izes a path that may not exist yet. BSD `realpath` (macOS) has no `-m`, and the device
# host is a Mac, so normalise without it: default relative paths against $PWD and squeeze duplicate
# slashes. Callers never pass `..` segments.
absolute_path() {
  local path="$1"
  case "$path" in
    /*) ;;
    *) path="$PWD/$path" ;;
  esac
  while [ "${path#*//}" != "$path" ]; do path="${path%%//*}/${path#*//}"; done
  printf '%s\n' "$path"
}

# Checks the wrapper's variables, applies the optional defaults and derives the paths. Exits 2 on a
# missing or malformed one, naming it, so a wrapper typo is not mistaken for a benchmark failure.
configure_device_script() {
  local name
  for name in ROOT AXIS TEST_CLASS BENCHMARK_TASK ADDITIONAL_OUT; do
    [ -n "${!name:-}" ] || usage "device-common.sh: the wrapper must set $name"
  done
  [ -d "$ROOT" ] || usage "device-common.sh: ROOT is not a directory: $ROOT"
  ROOT="$(cd "$ROOT" && pwd)"
  case "$AXIS" in
    *[!A-Za-z0-9._-]*) usage "device-common.sh: AXIS must match [A-Za-z0-9._-]+ (was '$AXIS')" ;;
  esac

  CLI_TASK="${CLI_TASK:-$DEFAULT_CLI_TASK}"
  BASELINE_ENV_VAR="${BASELINE_ENV_VAR:-$DEFAULT_BASELINE_ENV_VAR}"
  case "$BASELINE_ENV_VAR" in
    [A-Za-z_]*) ;;
    *) usage "device-common.sh: BASELINE_ENV_VAR must be a variable name (was '$BASELINE_ENV_VAR')" ;;
  esac
  case "$BASELINE_ENV_VAR" in
    *[!A-Za-z0-9_]*) usage "device-common.sh: BASELINE_ENV_VAR must be a variable name (was '$BASELINE_ENV_VAR')" ;;
  esac

  case "$ADDITIONAL_OUT" in
    /*) ;;
    *) ADDITIONAL_OUT="$ROOT/$ADDITIONAL_OUT" ;;
  esac

  OUT="$ROOT/build/perfbench-device/$AXIS"
  RESULT_FILE="results-$AXIS.json"
  DIFF_FILE="diff-$AXIS.json"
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
        flag "$label: pre-run hook failed (exit $rc) — nothing is measured, recorded or compared for it ($s)"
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

# Where this run's logs, current/ and recordings/ go. A full run owns $OUT; a single-Scenario run
# keeps to its own subdirectory so it can never overwrite the full run's results, diffs or logs.
set_run_dirs() {
  RUN_DIR="$OUT"
  [ -z "$SCENARIO" ] || RUN_DIR="$OUT/scenario-$SCENARIO"
  CURRENT="$RUN_DIR/current"
  RECORDINGS="$RUN_DIR/recordings"
}

# The baseline dir for one device, from its result's fingerprint (model + ABI), under the override root.
baseline_dir_for() {
  # -j (no trailing newline) so tr's complement doesn't turn the newline into a stray trailing '_'.
  local label override
  label="$(jq -jr '"\(.machine.model)-\(.machine.abi)"' "$1" 2>/dev/null | tr -c 'A-Za-z0-9._-' '_')"
  [ -n "$label" ] || label="unknown"
  override="${!BASELINE_ENV_VAR:-}"
  absolute_path "${override:-$ROOT/build/perfbench-baseline/device}/$label"
}

# The harness's device label for an attached serial: `<model>-<abi>` with every character outside
# [A-Za-z0-9._-] replaced by '_'. It is the key the result documents, the baselines and the
# time-series device tag all share, so a device with no document can still be named.
device_label_for() {
  local serial="$1" model abi
  model="$(bounded_probe adb -s "$serial" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
  abi="$(bounded_probe adb -s "$serial" shell getprop ro.product.cpu.abi 2>/dev/null | tr -d '\r')"
  # -c on a newline-less printf, so the complement does not turn a trailing newline into '_'.
  printf '%s-%s' "$model" "$abi" | tr -c 'A-Za-z0-9._-' '_'
}

# The benchmark's own explanation for a device that produced no document. A macrobenchmark
# device-state refusal (LOW-BATTERY, a locked screen) writes its reason into that device's message
# file, which is the only place the cause survives the failed Gradle task.
device_note() {
  local model="$1" dir file note
  [ -n "$model" ] || return 0
  dir="$(find "$ADDITIONAL_OUT" -maxdepth 4 -type d -name "$model - *" 2>/dev/null | head -1)"
  [ -n "$dir" ] || return 0
  file="$(find "$dir" -maxdepth 1 -name 'additionaltestoutput.benchmark.message_*' 2>/dev/null | head -1)"
  [ -n "$file" ] || return 0
  note="$(grep -m1 -E 'ERRORS \(not suppressed\)|low battery|Unable to|java\.lang\.' "$file" 2>/dev/null |
    tr -d '\r' | cut -c1-200)"
  printf '%s' "$note"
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

# Runs the axis once on every attached device. Each device's document is copied to
# $RECORDINGS/<pass>/<label>/ and to $CURRENT/<label>/, where the newest pass wins.
measure_axis() {
  local pass="$1" passes="$2" bench_rc=0 f label slot what
  local -a gradle_args
  slot="$(printf '%02d' "$pass")"
  what="the $AXIS benchmark (${TEST_CLASS##*.})"
  [ -z "$SCENARIO" ] || what="the $AXIS benchmark (${TEST_CLASS##*.}), scenario $SCENARIO only,"
  # No serial is passed: AGP fans the benchmark task out to every attached device, which keeps the
  # reused Gradle daemon in play (see the header on why pinning a serial doesn't).
  echo "==> Running $what on all devices — pass $pass of $passes"
  gradle_args=(
    --console=plain
    "-Pandroid.testInstrumentationRunnerArguments.class=$TEST_CLASS"
    "-Pandroid.testInstrumentationRunnerArguments.$ARG_ITERATIONS=$ITERATIONS"
  )
  [ -z "$SCENARIO" ] || gradle_args+=("-Pandroid.testInstrumentationRunnerArguments.$ARG_SCENARIO=$SCENARIO")
  rm -rf "$ADDITIONAL_OUT"
  # tee needs the run dir to exist; on a fresh checkout nothing has created it yet, and under pipefail
  # a failed tee would read as a failed benchmark.
  mkdir -p "$RUN_DIR"
  ./gradlew "${gradle_args[@]}" "$BENCHMARK_TASK" 2>&1 |
    tee "$RUN_DIR/last-run.log" || bench_rc=$?
  [ "$passes" -gt 1 ] && cp "$RUN_DIR/last-run.log" "$RUN_DIR/run-$slot.log"
  if [ "$bench_rc" -ne 0 ]; then
    # One phone refusing to start fails the whole Gradle task: macrobenchmark's LOW-BATTERY and other
    # device-state checks abort that device's test, and AGP treats the task as failed. The phones
    # that did measure have already written their documents, so keep them — the refusal belongs to
    # one cell, not to everyone else's measurement.
    echo "${Y}warning:${Z} the benchmark task exited $bench_rc — keeping the results it produced"
  fi

  while IFS= read -r f; do
    [ -n "$f" ] || continue
    label="$(basename "$(baseline_dir_for "$f")")"
    # AGP measures every attached device, including one the pre-run hook failed or skipped: its
    # document is not kept, so nothing is recorded or compared for a device that was never set up.
    hook_excluded "$label" && continue
    mkdir -p "$RECORDINGS/$slot/$label" "$CURRENT/$label"
    cp "$f" "$RECORDINGS/$slot/$label/$RESULT_FILE"
    cp "$f" "$CURRENT/$label/$RESULT_FILE"
  done <<<"$(find "$ADDITIONAL_OUT" -name "$RESULT_FILE" -type f 2>/dev/null | sort)"
}

# A scratch dir for one CLI call's output files, outside the tree so no run leaves anything behind.
cli_scratch_new() {
  CLI_SCRATCH="$(mktemp -d "${TMPDIR:-/tmp}/perfbench.XXXXXX")" || die "cannot create a scratch directory"
}
cli_scratch_drop() { rm -rf "$CLI_SCRATCH"; CLI_SCRATCH=""; }

# Records one device's baseline as the per-scenario median of its recordings in this run
# (`perfbench baseline`), and keeps those recordings under <baseline>/records/ for provenance.
# The merge writes to a temp file first, so a refused merge leaves the previous baseline in place.
# Returns non-zero (after a flag) when the merge is refused.
record_baseline() {
  local label="$1" baseline="$2" passes="$3" joined="" count=0 f summary i=0
  for f in "$RECORDINGS"/*/"$label/$RESULT_FILE"; do
    [ -f "$f" ] || continue
    joined="${joined:+$joined,}$f"
    count=$((count + 1))
  done
  mkdir -p "$baseline"
  # The summary (or the refusal) comes back in a file, never through stdout: a build can print its own
  # lines at configuration time even under -q, and those would otherwise be read as the CLI's output.
  # </dev/null: never let the merge's Gradle run read the caller's stdin.
  cli_scratch_new
  if ! ./gradlew -q --console=plain "$CLI_TASK" \
    --args="baseline --runs $joined --out $baseline/$RESULT_FILE.new --summary-out $CLI_SCRATCH/summary.txt" \
    </dev/null >/dev/null 2>&1; then
    summary="$(cat "$CLI_SCRATCH/summary.txt" 2>/dev/null)"
    cli_scratch_drop
    rm -f "$baseline/$RESULT_FILE.new"
    flag "$label: could not record the $AXIS baseline — $(printf '%s' "$summary" | grep -m1 '^Refusing' || echo 'perfbench baseline failed')"
    return 1
  fi
  summary="$(cat "$CLI_SCRATCH/summary.txt" 2>/dev/null)"
  cli_scratch_drop
  mv "$baseline/$RESULT_FILE.new" "$baseline/$RESULT_FILE"
  rm -rf "$baseline/records"
  mkdir -p "$baseline/records"
  for f in "$RECORDINGS"/*/"$label/$RESULT_FILE"; do
    [ -f "$f" ] || continue
    i=$((i + 1))
    cp "$f" "$baseline/records/$(printf '%02d' "$i")-$RESULT_FILE"
  done

  printf '    %-24s %srecorded%s (median of %d) → %s\n' "$label" "$B" "$Z" "$count" "$baseline/$RESULT_FILE"
  # Only the report: a cold CLI run can print build output first.
  printf '%s\n' "$summary" | sed -n '/^Baseline: /,$p' | tail -n +2 | sed 's/^/      /'
  if [ "$RECORD" -eq 0 ]; then
    flag "$label: no $AXIS baseline existed, so this run's single recording became it — re-record with --record for a median of $RECORD_RUNS"
  elif [ "$count" -lt "$passes" ]; then
    flag "$label: only $count of $passes recording passes produced a result — the baseline is the median of $count"
  fi
}

print_help() {
  cat <<EOF
device-$AXIS.sh — run the on-device $AXIS benchmark on every attached device and gate on a regression.

Runs $BENCHMARK_TASK filtered to $TEST_CLASS on all connected
devices, compares each device's measured $AXIS axis against its local baseline, and fails on a
regression or a test failure. A missing device is a flag (exit 3), not a failure.

Usage:
  scripts/benchmark/device-$AXIS.sh [options]

Options:
  --record             (re)record each device's baseline instead of gating against it: measure
                       --record-runs passes and keep each scenario's median recording
  --record-runs <n>    passes a --record measures                                   (default: 3)
  --threshold <ratio>  regress when a device's geometric-mean ratio drops below <ratio>  (default: 0.95)
  --scenario <id>      measure only this scenario. Not compared and not recorded: a Baseline holds
                       every scenario, so the run is measured and reported only. The Baseline and the
                       last full run's results and diff are left untouched. Cannot be used with --record.
  --iterations <n>     measured iterations per scenario                              (default: 5)

Environment:
  $BASELINE_ENV_VAR   baseline root (default build/perfbench-baseline/device)

Artifacts: build/perfbench-device/$AXIS/ (current/<device>/$RESULT_FILE, plus
current/<device>/$DIFF_FILE — the perfbench diff --json report — when the device was compared).
A single-scenario run writes build/perfbench-device/$AXIS/scenario-<id>/ instead, with no diff.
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
      --record) RECORD=1 ;;
      --record-runs) [ $# -ge 2 ] || usage "--record-runs needs a value"; RECORD_RUNS="$2"; shift ;;
      --record-runs=*) RECORD_RUNS="${1#--record-runs=}" ;;
      --threshold) [ $# -ge 2 ] || usage "--threshold needs a value"; THRESHOLD="$2"; shift ;;
      --threshold=*) THRESHOLD="${1#--threshold=}" ;;
      --scenario) [ $# -ge 2 ] || usage "--scenario needs a value"; SCENARIO="$2"; shift ;;
      --scenario=*) SCENARIO="${1#--scenario=}" ;;
      --iterations) [ $# -ge 2 ] || usage "--iterations needs a value"; ITERATIONS="$2"; shift ;;
      --iterations=*) ITERATIONS="${1#--iterations=}" ;;
      -*) usage "unknown option: $1" ;;
      *) usage "unexpected argument: $1" ;;
    esac
    shift
  done

  awk -v t="$THRESHOLD" 'BEGIN { exit !(t + 0 > 0 && t + 0 <= 1) }' ||
    usage "--threshold must be a ratio in (0, 1] (was '$THRESHOLD')"
  case "$RECORD_RUNS" in
    '' | *[!0-9]* | 0) usage "--record-runs must be a positive integer (was '$RECORD_RUNS')" ;;
  esac
  case "$ITERATIONS" in
    '' | *[!0-9]* | 0) usage "--iterations must be a positive integer (was '$ITERATIONS')" ;;
  esac
  # The id becomes a directory name and a Gradle argument, so keep it to plain characters.
  case "$SCENARIO" in
    *[!A-Za-z0-9._-]*) usage "--scenario must match [A-Za-z0-9._-]+ (was '$SCENARIO')" ;;
  esac
  if [ -n "$SCENARIO" ] && [ "$RECORD" -eq 1 ]; then
    usage "--scenario cannot be combined with --record: a Baseline covers every scenario, so record a full run"
  fi
  set_run_dirs

  command -v adb >/dev/null || die "adb not found on PATH"
  command -v jq >/dev/null || die "jq not found on PATH (needed to read the diff report)"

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
  # per-device pass below rather than failing here.
  #
  # The UI scenarios drive portrait layouts, so auto-rotate goes off and the natural rotation is
  # pinned too: a phone lying on its side otherwise turns the app to landscape, a different layout
  # from the one the baseline measured. This must happen here, before the instrumentation connects.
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
  # A gate measures once. `--record` measures $RECORD_RUNS passes and records each device's
  # per-scenario median (see record_baseline): one recording is a single draw from a noisy
  # distribution, and a baseline that happens to be a fast draw makes later runs look regressed.
  local passes=1 pass
  [ "$RECORD" -eq 1 ] && passes="$RECORD_RUNS"
  rm -rf "$CURRENT" "$RECORDINGS"
  mkdir -p "$CURRENT"
  for ((pass = 1; pass <= passes; pass++)); do
    measure_axis "$pass" "$passes"
  done

  # ---- record or gate, per device ------------------------------------------
  local regressed=0
  local flagged=0
  local compared=0
  local recorded=0
  local measured=0
  local dir baseline label report mean diff_rc refusal
  # A glob, not a read loop: the per-device diff runs Gradle, which would otherwise inherit the
  # loop's stdin and swallow the remaining entries.
  for dir in "$CURRENT"/*/; do
    [ -f "$dir$RESULT_FILE" ] || continue
    baseline="$(baseline_dir_for "$dir$RESULT_FILE")"
    label="$(basename "$baseline")"

    if [ -n "$SCENARIO" ]; then
      # Neither compared nor recorded (see the header): just say where the document is.
      printf '    %-24s measured scenario %s → %s\n' "$label" "$SCENARIO" "$CURRENT/$label/$RESULT_FILE"
      measured=$((measured + 1))
      continue
    fi

    # A refused or failed compare must leave no diff document behind for a consumer to pick up.
    rm -f "$CURRENT/$label/$DIFF_FILE"

    if [ "$RECORD" -eq 1 ] || [ ! -f "$baseline/$RESULT_FILE" ]; then
      if record_baseline "$label" "$baseline" "$passes"; then
        recorded=$((recorded + 1))
      else
        flagged=1
      fi
      continue
    fi

    # Diff against the sanitized copy, never $f: AGP's per-device output dir is named after the
    # device (e.g. "Pixel 6a - 13"), and its spaces would be split by Gradle's --args into bogus
    # positional arguments. $CURRENT/$label/$RESULT_FILE is the space-free copy made above.
    # </dev/null: never let the diff's Gradle run read the caller's stdin.
    # The report and a refusal's reason come back in files (see record_baseline): stdout is only for
    # humans, and a noisy build must not be able to disable the comparison.
    cli_scratch_new
    ./gradlew -q --console=plain "$CLI_TASK" \
      --args="diff --a $baseline/$RESULT_FILE --b $CURRENT/$label/$RESULT_FILE --json --out $CLI_SCRATCH/report.json --refusal-out $CLI_SCRATCH/refusal.txt" \
      </dev/null >/dev/null 2>&1
    diff_rc=$?
    report="$(cat "$CLI_SCRATCH/report.json" 2>/dev/null)"
    refusal="$(head -1 "$CLI_SCRATCH/refusal.txt" 2>/dev/null)"
    cli_scratch_drop
    if [ "$diff_rc" -ne 0 ]; then
      flag "$label: diff failed for the $AXIS axis"
      flagged=1
      continue
    fi
    if ! printf '%s' "$report" | jq -e '.geometric_mean' >/dev/null 2>&1; then
      # No report: the harness refused to compare (scenario drift, fixture mismatch). Not a regression.
      flag "$label: cannot compare the $AXIS axis — ${refusal:-the perfbench CLI wrote neither a report nor a reason}"
      flagged=1
      continue
    fi
    # Keep the diff beside the result it compared, so a consumer (one that reads
    # diff-<axis>.json next to results-<axis>.json) needn't re-run the compare.
    printf '%s\n' "$report" >"$CURRENT/$label/$DIFF_FILE"
    mean="$(printf '%s' "$report" | jq -r '.geometric_mean')"
    compared=$((compared + 1))
    if awk -v m="$mean" -v t="$THRESHOLD" 'BEGIN { exit !(m < t) }'; then
      printf '    %-24s %sx  %sREGRESSION%s\n' "$label" "$mean" "$R" "$Z"
      regressed=1
    else
      printf '    %-24s %sx  %sok%s\n' "$label" "$mean" "$G" "$Z"
    fi
  done

  # ---- devices that produced nothing ---------------------------------------
  # A device the run attached but that has no document refused to start (macrobenchmark's
  # LOW-BATTERY and other device-state checks abort its test) or never reached the measurement.
  # Name each one and fail the axis, but only their own cells: every phone that did measure has
  # already printed its verdict above, and an unattended runner attributes the outcome per device from those
  # lines. This is what stops one drained phone from discarding the whole run's data.
  local missing=0
  local missing_labels=""
  local model note
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    model="$(bounded_probe adb -s "$s" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
    label="$(device_label_for "$s")"
    [ -f "$CURRENT/$label/$RESULT_FILE" ] && continue
    note="$(device_note "$model")"
    flag "$label: no $AXIS result — ${note:-the benchmark produced no document for this device}"
    missing=$((missing + 1))
    missing_labels="$missing_labels $label"
  done <<<"$ready"

  # ---- verdict -------------------------------------------------------------
  if [ "$regressed" -eq 1 ]; then
    echo "${R}${B}x the $AXIS axis regressed on at least one device${Z} — re-run once to rule out noise, or --record to accept"
    return "$EXIT_FAIL"
  fi
  if [ "$missing" -gt 0 ]; then
    echo "${R}${B}x no $AXIS result from${missing_labels}${Z} — charge and unlock the device(s) and re-run"
    return "$EXIT_FAIL"
  fi
  if [ -n "$HOOK_FAILED_LABELS" ]; then
    echo "${R}${B}x pre-run hook failed on${HOOK_FAILED_LABELS}${Z} — the other device(s) measured normally; fix the setup and re-run"
    return "$EXIT_FAIL"
  fi
  if [ -n "$SCENARIO" ]; then
    echo "${G}${B}✔ measured scenario $SCENARIO${Z} ($measured device(s)) — NOT compared with the Baseline and nothing recorded: a Baseline covers every scenario; the Baseline and the last full run's diff are untouched — artifacts in $RUN_DIR/"
    return "$EXIT_PASS"
  fi
  if [ "$flagged" -eq 1 ] || [ -n "$HOOK_SKIPPED_LABELS" ]; then
    echo "${Y}flagged${Z}: no regression found in the $compared device(s) compared — see the flags above for what was skipped"
    return "$EXIT_PASS"
  fi
  if [ "$recorded" -gt 0 ] && [ "$compared" -eq 0 ]; then
    echo "${G}${B}✔ recorded $recorded $AXIS baseline(s)${Z} — re-run without --record to gate — artifacts in $OUT/"
    return "$EXIT_PASS"
  fi
  echo "${G}${B}✔ no $AXIS regression${Z} ($compared device(s) compared) — artifacts in $OUT/"
  return "$EXIT_PASS"
}
