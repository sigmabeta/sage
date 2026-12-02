#!/usr/bin/env bash
#
# device-script-test.sh — tests for scripts/device-common.sh without a phone or a build.
#
# Runs a wrapper (written here, the way an app writes its own) against stub `adb` and `gradlew`
# commands in a throwaway app root, with the real `jq`, under /bin/bash — macOS's is 3.2, which is
# the oldest this script has to run on. All devices and serials are fake.
#
# Two kinds of check:
#   golden   behaviour that existed before this script moved into SAGE: exit code, output, and the
#            files left behind must equal golden/<case>.txt. Those files were captured from the
#            original app-local script on these same stubs (see "Regenerating" in the README), so
#            a drift in a verdict line, exit code, file name or location fails here.
#   direct   the new behaviour (single Scenario, iterations, wrapper variables), asserted in place.
#
# Usage: device-script-test.sh                        run every check
#        DEVICE_COMMON_UNDER_TEST=<file> ...         run against another copy of the script (used to
#                                                    show the regression tests catch the old behaviour)
#        LEGACY_DIR=<dir> device-script-test.sh       regenerate golden/ from the original script:
#                                                     <dir>/scripts/benchmark/device-{common,ui}.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMMON="${DEVICE_COMMON_UNDER_TEST:-$(cd "$HERE/.." && pwd)/device-common.sh}"
GOLDEN="$HERE/golden"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
TMP="$(cd "$TMP" && pwd)"

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }

assert_eq() { # name expected actual
  if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi
}
assert_contains() { # name haystack needle
  case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac
}
assert_not_contains() {
  case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac
}
assert_file() { if [ -f "$2" ]; then ok; else bad "$1: missing file $2"; fi; }
assert_no_file() { if [ -e "$2" ]; then bad "$1: unexpected file $2"; else ok; fi; }

# ---- a throwaway app root --------------------------------------------------
# new_case <name>: fresh app root + stub dir, no devices, a ui wrapper.
new_case() {
  CASE="$1"
  WRAPPER_EXTRA=""
  CASE_DIR="$TMP/$CASE${GOLDEN_NOISE:+-noise$GOLDEN_NOISE}"
  ROOT="$CASE_DIR/app"
  export STUB_DIR="$CASE_DIR/stub"
  mkdir -p "$ROOT/scripts/benchmark" "$STUB_DIR/dev" "$CASE_DIR/bin"
  : >"$STUB_DIR/devices"
  cp "$HERE/stubs/adb" "$CASE_DIR/bin/adb"
  cp "$HERE/stubs/gradlew" "$ROOT/gradlew"
  chmod +x "$CASE_DIR/bin/adb" "$ROOT/gradlew"
  export STUB_ADDITIONAL_OUT="$ROOT/benchmark/build/outputs/connected_android_test_additional_output"
  export STUB_AXIS=ui
  unset STUB_RESULT_SERIALS STUB_REFUSE_SERIALS STUB_BENCH_RC STUB_DIFF STUB_BASELINE_REFUSE STUB_NOISE
  unset EXAMPLE_PERF_BASELINE
  [ -z "${GOLDEN_NOISE:-}" ] || export STUB_NOISE="$GOLDEN_NOISE"
  if [ -n "${LEGACY_DIR:-}" ]; then
    cp "$LEGACY_DIR/scripts/benchmark/device-common.sh" "$LEGACY_DIR/scripts/benchmark/device-ui.sh" \
      "$ROOT/scripts/benchmark/"
  else
    write_wrapper
  fi
  # The baseline root is pinned inside the case dir so no run can touch a real baseline.
  export EXAMPLE_PERF_BASELINE="$CASE_DIR/baselines"
}

# The wrapper an app writes: sets its variables, sources SAGE's script, calls the entry point.
# $WRAPPER_EXTRA is spliced in for the checks that vary a variable.
write_wrapper() {
  cat >"$ROOT/scripts/benchmark/device-ui.sh" <<EOF
#!/usr/bin/env bash
set -uo pipefail
ROOT="\$(cd "\$(dirname "\${BASH_SOURCE[0]}")/../.." && pwd)"
AXIS="ui"
TEST_CLASS="com.example.app.benchmark.UiScrollBenchmark"
BENCHMARK_TASK=":benchmark:connectedBenchmarkAndroidTest"
ADDITIONAL_OUT="benchmark/build/outputs/connected_android_test_additional_output"
BASELINE_ENV_VAR="EXAMPLE_PERF_BASELINE"
${WRAPPER_EXTRA:-}
source "$COMMON"
benchmark_device_main "\$@"
EOF
  chmod +x "$ROOT/scripts/benchmark/device-ui.sh"
}

# add_device <serial> <model> <abi> [hardware-serial]
add_device() {
  mkdir -p "$STUB_DIR/dev/$1"
  printf '%s' "$2" >"$STUB_DIR/dev/$1/model"
  printf '%s' "$3" >"$STUB_DIR/dev/$1/abi"
  printf '%s' "${4:-HW-$1}" >"$STUB_DIR/dev/$1/serialno"
  echo "$1" >>"$STUB_DIR/devices"
}

# run_wrapper <args…>: runs the ui wrapper; sets RC and OUTPUT (stdout+stderr, paths made stable).
run_wrapper() {
  OUTPUT="$(cd "$CASE_DIR" && PATH="$CASE_DIR/bin:$PATH" /bin/bash "$ROOT/scripts/benchmark/device-ui.sh" "$@" 2>&1 </dev/null)"
  RC=$?
  OUTPUT="$(printf '%s\n' "$OUTPUT" | sed "s#$CASE_DIR#<CASE>#g")"
}

files_listing() {
  (cd "$CASE_DIR" && find app/build app/benchmark baselines -type f 2>/dev/null | LC_ALL=C sort)
}

# record_step <label> <args…> — golden transcript of one invocation.
TRANSCRIPT=""
record_step() {
  local label="$1"
  shift
  run_wrapper "$@"
  TRANSCRIPT="$TRANSCRIPT=== $label: ${*:-(no args)}"$'\n'"exit: $RC"$'\n'"$OUTPUT"$'\n'"--- files"$'\n'"$(files_listing)"$'\n\n'
}

# golden_check — compare (or, with LEGACY_DIR, write) the transcript for this case.
golden_check() {
  local file="$GOLDEN/$CASE.txt"
  if [ -n "${LEGACY_DIR:-}" ]; then
    mkdir -p "$GOLDEN"
    printf '%s' "$TRANSCRIPT" >"$file"
    echo "wrote $file"
  elif [ ! -f "$file" ]; then
    bad "golden/$CASE.txt is missing"
  elif [ "$(cat "$file")" = "$(printf '%s' "$TRANSCRIPT")" ]; then
    ok
  else
    bad "$CASE differs from golden/$CASE.txt:"
    printf '%s' "$TRANSCRIPT" | diff "$file" - >&2
  fi
  TRANSCRIPT=""
}

one_phone() { add_device FAKE0001 "Fake Phone 1" arm64-v8a; STUB_RESULT_SERIALS="FAKE0001"; export STUB_RESULT_SERIALS; }
two_phones() {
  add_device FAKE0001 "Fake Phone 1" arm64-v8a
  add_device FAKE0002 "Fake Phone 2" armeabi-v7a
  STUB_RESULT_SERIALS="FAKE0001 FAKE0002"; export STUB_RESULT_SERIALS
}

BASE_LABEL="Fake_Phone_1-arm64-v8a"

# =============================================================================
# golden cases: behaviour that must not change
# =============================================================================
# The golden cases, run once against a quiet build and again with a build that prints noise lines to
# stdout around the CLI's own output (GOLDEN_NOISE=1: before it; 2: before and after). A noisy build
# must not change a single byte of the script's behaviour, so the same golden files apply.
run_golden_cases() {
  new_case no_device
  record_step run
  golden_check

  new_case duplicate_transport
  add_device FAKE0001 "Fake Phone 1" arm64-v8a SAME-HW
  add_device FAKE0002 "Fake Phone 1" arm64-v8a SAME-HW
  record_step run
  golden_check

  new_case first_run_records
  one_phone
  record_step first
  golden_check

  new_case gate_held
  one_phone
  export STUB_DIFF=held
  record_step record --record
  record_step gate
  golden_check

  new_case gate_regressed
  one_phone
  record_step record --record
  STUB_DIFF=regressed; export STUB_DIFF
  record_step gate
  record_step gate-looser --threshold 0.5
  golden_check

  new_case compare_refused
  one_phone
  record_step record --record
  STUB_DIFF=refused; export STUB_DIFF
  record_step gate
  golden_check

  new_case diff_failed
  one_phone
  record_step record --record
  STUB_DIFF=fail; export STUB_DIFF
  record_step gate
  golden_check

  new_case record_passes
  two_phones
  record_step record --record --record-runs 2
  golden_check

  new_case baseline_refused
  one_phone
  STUB_BASELINE_REFUSE=1; export STUB_BASELINE_REFUSE
  record_step record --record
  golden_check

  new_case partial_results
  two_phones
  STUB_RESULT_SERIALS="FAKE0001"
  STUB_REFUSE_SERIALS="FAKE0002"
  export STUB_RESULT_SERIALS STUB_REFUSE_SERIALS
  record_step first
  golden_check

  new_case bench_task_fails_results_kept
  one_phone
  STUB_BENCH_RC=1; export STUB_BENCH_RC
  record_step first
  golden_check

  new_case usage_errors
  one_phone
  record_step bad-threshold --threshold 2
  record_step bad-record-runs --record-runs 0
  record_step unknown-option --frobnicate
  record_step stray-argument stray
  golden_check

}

GOLDEN_NOISE=""
run_golden_cases
if [ -z "${LEGACY_DIR:-}" ]; then
  for GOLDEN_NOISE in 1 2; do
    run_golden_cases
  done
fi
GOLDEN_NOISE=""

# Regenerating goldens runs only the cases above, against the original script.
if [ -n "${LEGACY_DIR:-}" ]; then exit 0; fi

# =============================================================================
# direct checks: new behaviour
# =============================================================================

# -- the full run passes the iteration count and no scenario ------------------
new_case iterations_default
one_phone
run_wrapper
assert_eq "full run exit" 0 "$RC"
assert_contains "iterations default 5" "$(cat "$STUB_DIR/gradle.log")" \
  "-Pandroid.testInstrumentationRunnerArguments.net.sigmabeta.sage.perfbench.iterations=5"
assert_contains "test class passed" "$(cat "$STUB_DIR/gradle.log")" \
  "-Pandroid.testInstrumentationRunnerArguments.class=com.example.app.benchmark.UiScrollBenchmark"
assert_not_contains "no scenario argument on a full run" "$(cat "$STUB_DIR/gradle.log")" "perfbench.scenario"
assert_contains "benchmark task" "$(cat "$STUB_DIR/gradle.log")" ":benchmark:connectedBenchmarkAndroidTest"
assert_contains "default CLI task" "$(cat "$STUB_DIR/gradle.log")" "gradlew -q --console=plain :sage:testing:perfbench:run"

new_case iterations_flag
one_phone
run_wrapper --iterations 9
assert_contains "iterations 9" "$(cat "$STUB_DIR/gradle.log")" "perfbench.iterations=9"
run_wrapper --iterations=0
assert_eq "iterations 0 is usage" 2 "$RC"
run_wrapper --iterations x
assert_eq "iterations x is usage" 2 "$RC"

# -- a noisy build leaves the diff document exactly as the CLI wrote it ------
new_case noisy_diff_document
one_phone
STUB_NOISE=2; export STUB_NOISE
run_wrapper --record --record-runs 1
STUB_DIFF=held; export STUB_DIFF
run_wrapper
assert_eq "noisy compare exit" 0 "$RC"
assert_eq "noisy diff document" '{"geometric_mean":1.02,"threshold":0.95,"regressed":false,"axes":{}}' \
  "$(cat "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/diff-ui.json")"
assert_contains "noisy compare verdict" "$OUTPUT" "1.02x  ok"
STUB_DIFF=refused; export STUB_DIFF
run_wrapper
assert_contains "refusal reason, not noise" "$OUTPUT" "cannot compare the ui axis — Refusing to compare: scenario sets differ"
assert_not_contains "no firebase line in the flag" "$OUTPUT" "Including firebase"
assert_no_file "a refusal leaves no diff" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/diff-ui.json"
run_wrapper --record
assert_contains "noisy record summary" "$OUTPUT" "scenario_a  spread 1.0%"
assert_not_contains "noise not in the record summary" "$OUTPUT" "Including firebase"
STUB_BASELINE_REFUSE=1; export STUB_BASELINE_REFUSE
run_wrapper --record
assert_contains "refused merge reason" "$OUTPUT" "could not record the ui baseline — Refusing to merge: scenario sets differ"

# -- a Fixture-hash refusal is a flag, not a regression: no diff file, Baseline untouched ----
for fixture_case in fixture_differs:"baseline 1a2b3c, current 4d5e6f" fixture_one_sided:"baseline has none, current 4d5e6f"; do
  new_case "refused_${fixture_case%%:*}"
  one_phone
  run_wrapper --record --record-runs 1
  FIXTURE_BASELINE="$CASE_DIR/baselines/$BASE_LABEL/results-ui.json"
  baseline_before="$(cksum <"$FIXTURE_BASELINE")"
  STUB_DIFF="${fixture_case%%:*}"; export STUB_DIFF
  run_wrapper
  assert_contains "${fixture_case%%:*} is shown as a refusal" "$OUTPUT" \
    "cannot compare the ui axis — Refusing to compare: fixture hash differs (${fixture_case#*:})"
  assert_not_contains "${fixture_case%%:*} is not a regression" "$OUTPUT" "regressed"
  assert_no_file "${fixture_case%%:*} leaves no diff" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/diff-ui.json"
  assert_eq "${fixture_case%%:*} leaves the Baseline untouched" "$baseline_before" "$(cksum <"$FIXTURE_BASELINE")"
  unset STUB_DIFF
done

# -- a single scenario never touches the Baseline or the full run's artifacts --
new_case single_scenario
one_phone
run_wrapper --record --record-runs 1
STUB_DIFF=held; export STUB_DIFF
run_wrapper
assert_eq "full gate exit" 0 "$RC"
BASELINE="$CASE_DIR/baselines/$BASE_LABEL/results-ui.json"
CUR="$ROOT/build/perfbench-device/ui/current/$BASE_LABEL"
assert_file "baseline exists" "$BASELINE"
assert_file "full diff exists" "$CUR/diff-ui.json"
before_sum="$(cat "$BASELINE" "$CUR/diff-ui.json" "$CUR/results-ui.json" "$ROOT/build/perfbench-device/ui/last-run.log" | cksum)"
before_cli="$(grep -c 'perfbench:run' "$STUB_DIR/gradle.log")"
STUB_DIFF=regressed; export STUB_DIFF # would fail the run if a comparison happened
run_wrapper --scenario home_scroll --iterations 3
assert_eq "scenario exit" 0 "$RC"
assert_contains "says not compared" "$OUTPUT" "NOT compared with the Baseline"
assert_contains "says baseline untouched" "$OUTPUT" "Baseline and the last full run's diff are untouched"
assert_contains "scenario arg" "$(cat "$STUB_DIR/gradle.log")" \
  "-Pandroid.testInstrumentationRunnerArguments.net.sigmabeta.sage.perfbench.scenario=home_scroll"
assert_contains "iterations with scenario" "$(cat "$STUB_DIR/gradle.log")" "perfbench.iterations=3"
after_sum="$(cat "$BASELINE" "$CUR/diff-ui.json" "$CUR/results-ui.json" "$ROOT/build/perfbench-device/ui/last-run.log" | cksum)"
assert_eq "baseline, diff, current result and log unchanged" "$before_sum" "$after_sum"
assert_eq "no CLI (diff/baseline) call for a scenario run" "$before_cli" "$(grep -c 'perfbench:run' "$STUB_DIR/gradle.log")"
SC="$ROOT/build/perfbench-device/ui/scenario-home_scroll"
assert_file "scenario result" "$SC/current/$BASE_LABEL/results-ui.json"
assert_file "scenario log" "$SC/last-run.log"
assert_no_file "no diff for a scenario run" "$SC/current/$BASE_LABEL/diff-ui.json"
assert_contains "scenario output path" "$OUTPUT" "scenario-home_scroll/current/$BASE_LABEL/results-ui.json"

new_case single_scenario_first_run_records_nothing
one_phone
run_wrapper --scenario only_one
assert_eq "scenario with no Baseline exit" 0 "$RC"
assert_no_file "a scenario run does not become the Baseline" "$CASE_DIR/baselines"

new_case single_scenario_no_result
add_device FAKE0001 "Fake Phone 1" arm64-v8a
run_wrapper --scenario nope
assert_eq "scenario with no document fails" 1 "$RC"
assert_contains "names the phone" "$OUTPUT" "Fake_Phone_1-arm64-v8a: no ui result"

new_case scenario_usage
one_phone
run_wrapper --scenario a --record
assert_eq "--scenario with --record" 2 "$RC"
assert_contains "explains why" "$OUTPUT" "--scenario cannot be combined with --record"
run_wrapper --scenario 'a b'
assert_eq "scenario id with a space" 2 "$RC"
run_wrapper --scenario
assert_eq "--scenario without a value" 2 "$RC"
run_wrapper --scenario=x_1.y
assert_eq "--scenario= form" 0 "$RC"
assert_contains "scenario= value used" "$(cat "$STUB_DIR/gradle.log")" "perfbench.scenario=x_1.y"

# -- the wrapper variables -----------------------------------------------------
new_case custom_variables
one_phone
WRAPPER_EXTRA='CLI_TASK=":tools:perfbench:run"
BASELINE_ENV_VAR="MY_APP_BASELINE"
ADDITIONAL_OUT="'"$STUB_ADDITIONAL_OUT"'"'
write_wrapper
unset EXAMPLE_PERF_BASELINE
export MY_APP_BASELINE="$CASE_DIR/elsewhere"
run_wrapper
assert_eq "custom variables exit" 0 "$RC"
assert_file "baseline under the custom env var's root" "$CASE_DIR/elsewhere/$BASE_LABEL/results-ui.json"
assert_contains "custom CLI task used" "$(cat "$STUB_DIR/gradle.log")" ":tools:perfbench:run"
assert_not_contains "default CLI task not used" "$(cat "$STUB_DIR/gradle.log")" ":sage:testing:perfbench:run"
unset MY_APP_BASELINE

new_case default_baseline_location
one_phone
WRAPPER_EXTRA='unset BASELINE_ENV_VAR'
write_wrapper
unset EXAMPLE_PERF_BASELINE
run_wrapper
assert_file "default baseline root under ROOT/build" "$ROOT/build/perfbench-baseline/device/$BASE_LABEL/results-ui.json"
export SAGE_PERFBENCH_BASELINE="$CASE_DIR/default-env"
run_wrapper --record --record-runs 1
assert_file "default env var name honoured" "$CASE_DIR/default-env/$BASE_LABEL/results-ui.json"
unset SAGE_PERFBENCH_BASELINE

# ROOT is the wrapper's, not the script's location: the wrapper sources the script from outside ROOT
# (COMMON is not under the app root in these tests) and everything still lands under ROOT.
new_case root_is_the_wrappers
one_phone
run_wrapper
assert_file "artifacts under the wrapper's ROOT" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
assert_no_file "nothing written beside the SAGE script" "$(dirname "$COMMON")/build"

# Each required variable is named when missing, and the run exits 2 before touching adb or Gradle.
for var in ROOT AXIS TEST_CLASS BENCHMARK_TASK ADDITIONAL_OUT; do
  new_case "missing_$var"
  one_phone
  WRAPPER_EXTRA="unset $var"
  write_wrapper
  run_wrapper
  assert_eq "missing $var exit" 2 "$RC"
  assert_contains "missing $var named" "$OUTPUT" "the wrapper must set $var"
  assert_no_file "missing $var: gradle untouched" "$STUB_DIR/gradle.log"
  assert_no_file "missing $var: adb untouched" "$STUB_DIR/adb.log"
done

new_case bad_baseline_env_name
one_phone
WRAPPER_EXTRA='BASELINE_ENV_VAR="NOT A NAME"'
write_wrapper
run_wrapper
assert_eq "bad env var name exit" 2 "$RC"

# -- help documents the new options -------------------------------------------
new_case help
run_wrapper -h
assert_eq "help exit" 0 "$RC"
assert_contains "help --scenario" "$OUTPUT" "--scenario <id>"
assert_contains "help --iterations" "$OUTPUT" "--iterations <n>"
assert_contains "help env var" "$OUTPUT" "EXAMPLE_PERF_BASELINE   baseline root"

# -- no device work happens before the skip -----------------------------------
new_case skip_touches_nothing
run_wrapper
assert_eq "skip exit" 3 "$RC"
assert_no_file "no gradle on skip" "$STUB_DIR/gradle.log"

# =============================================================================
# the pre-run hook: per-device setup an app needs before its first measurement
# =============================================================================
# The hook is a stub script in a directory whose name has a space. It logs what it was given, to
# $STUB_DIR/hook.log, one line per call; STUB_HOOK_FAIL / STUB_HOOK_SKIP list serials it exits 1 / 3 for.
HOOK_NAME="hook dir/pre run.sh"
write_hook() {
  mkdir -p "$CASE_DIR/hook dir"
  cat >"$CASE_DIR/$HOOK_NAME" <<'EOF'
#!/usr/bin/env bash
stdin_bytes="$(cat | wc -c | tr -d ' ')"
wakes="$(grep -c "^adb -s $1 shell input keyevent KEYCODE_WAKEUP" "$STUB_DIR/adb.log" 2>/dev/null)"
gradle="no"; [ -f "$STUB_DIR/gradle.log" ] && gradle="yes"
echo "args=[$1|$2|$3|$4] env=[$PERFBENCH_SERIAL|$PERFBENCH_AXIS|$PERFBENCH_DEVICE_LABEL|$PERFBENCH_OUT_DIR|$ANDROID_SERIAL] stdin=$stdin_bytes woken=$wakes gradle_started=$gradle" >>"$STUB_DIR/hook.log"
adb -s "$1" shell echo staged
echo "hook says hello for $1"
case " ${STUB_HOOK_FAIL:-} " in *" $1 "*) echo "hook says no for $1" >&2; exit 1 ;; esac
case " ${STUB_HOOK_SKIP:-} " in *" $1 "*) exit 3 ;; esac
exit 0
EOF
  chmod +x "$CASE_DIR/$HOOK_NAME"
}
# hook_case <name>: a case whose wrapper names the stub hook.
hook_case() {
  new_case "$1"
  write_hook
  WRAPPER_EXTRA='PRE_RUN_HOOK="'"$CASE_DIR/$HOOK_NAME"'"'
  write_wrapper
  unset STUB_HOOK_FAIL STUB_HOOK_SKIP STUB_ADB_READS_STDIN
}
FAKE2_LABEL="Fake_Phone_2-armeabi-v7a"

hook_case hook_runs_per_device_before_measuring
two_phones
unset ANDROID_SERIAL
run_wrapper
HOOK_LOG="$(cat "$STUB_DIR/hook.log")"
assert_eq "hook full run exit" 0 "$RC"
assert_eq "hook called once per device" 2 "$(grep -c . "$STUB_DIR/hook.log")"
assert_contains "hook gets serial, axis, label, output dir as arguments" "$HOOK_LOG" \
  "args=[FAKE0001|ui|$BASE_LABEL|$ROOT/build/perfbench-device/ui]"
assert_contains "hook gets the same as environment, and ANDROID_SERIAL" "$HOOK_LOG" \
  "env=[FAKE0002|ui|$FAKE2_LABEL|$ROOT/build/perfbench-device/ui|FAKE0002]"
assert_contains "hook runs after the wake" "$HOOK_LOG" "woken=1 gradle_started=no"
assert_contains "hook stdin is empty" "$HOOK_LOG" "stdin=0 "
assert_contains "hook output is shown" "$OUTPUT" "hook says hello for FAKE0002"
assert_contains "hook can drive its own device through adb" "$(cat "$STUB_DIR/adb.log")" "adb -s FAKE0001 shell echo staged"
assert_file "hook did not stop results" "$ROOT/build/perfbench-device/ui/current/$FAKE2_LABEL/results-ui.json"
assert_not_contains "hook environment does not leak into the run" "$(cat "$STUB_DIR/gradle.env")" "PERFBENCH_"
assert_not_contains "hook's ANDROID_SERIAL does not leak into the run" "$(cat "$STUB_DIR/gradle.env")" "ANDROID_SERIAL"
assert_contains "the run's environment was captured" "$(cat "$STUB_DIR/gradle.env")" "STUB_DIR="

# stdin: a real adb reads it, and the hook runs inside a loop over the device list
hook_case hook_cannot_swallow_the_device_list
two_phones
export STUB_ADB_READS_STDIN=1
run_wrapper
assert_eq "stdin-reading adb exit" 0 "$RC"
assert_eq "both devices reached the hook" 2 "$(grep -c . "$STUB_DIR/hook.log")"
unset STUB_ADB_READS_STDIN

hook_case hook_in_a_single_scenario_run_uses_the_scenario_dir
one_phone
run_wrapper --scenario home_scroll
assert_contains "scenario run hook output dir" "$(cat "$STUB_DIR/hook.log")" \
  "|$ROOT/build/perfbench-device/ui/scenario-home_scroll]"

hook_case hook_runs_once_per_device_not_per_pass
one_phone
run_wrapper --record --record-runs 3
assert_eq "recording passes call the hook once" 1 "$(grep -c . "$STUB_DIR/hook.log")"

hook_case hook_failure_aborts_only_that_device
two_phones
STUB_HOOK_FAIL="FAKE0002"; export STUB_HOOK_FAIL
run_wrapper --record --record-runs 1
assert_eq "hook failure fails the run" 1 "$RC"
assert_contains "hook failure is reported with the device" "$OUTPUT" "$FAKE2_LABEL: pre-run hook failed (exit 1)"
assert_contains "hook's own message is kept" "$OUTPUT" "hook says no for FAKE0002"
assert_contains "the verdict names it" "$OUTPUT" "pre-run hook failed on $FAKE2_LABEL"
assert_file "the other device is measured and recorded" "$CASE_DIR/baselines/$BASE_LABEL/results-ui.json"
assert_no_file "no result for the failed device" "$ROOT/build/perfbench-device/ui/current/$FAKE2_LABEL"
assert_no_file "no recording for the failed device" "$ROOT/build/perfbench-device/ui/recordings/01/$FAKE2_LABEL"
assert_no_file "no baseline for the failed device" "$CASE_DIR/baselines/$FAKE2_LABEL"
assert_not_contains "not reported again as a missing result" "$OUTPUT" "no ui result"
unset STUB_HOOK_FAIL

hook_case hook_failure_on_every_device_never_starts_gradle
one_phone
STUB_HOOK_FAIL="FAKE0001"; export STUB_HOOK_FAIL
run_wrapper
assert_eq "all hooks failed exit" 1 "$RC"
assert_no_file "gradle not started" "$STUB_DIR/gradle.log"
assert_no_file "no results written" "$ROOT/build/perfbench-device/ui/current"
unset STUB_HOOK_FAIL

hook_case hook_exit_3_skips_that_device
two_phones
STUB_HOOK_SKIP="FAKE0002"; export STUB_HOOK_SKIP
run_wrapper --record --record-runs 1
assert_eq "a skipped device is not a failure" 0 "$RC"
assert_contains "the skip is flagged" "$OUTPUT" "$FAKE2_LABEL: skipped by the pre-run hook (exit 3)"
assert_file "the other device is recorded" "$CASE_DIR/baselines/$BASE_LABEL/results-ui.json"
assert_no_file "no result for the skipped device" "$ROOT/build/perfbench-device/ui/current/$FAKE2_LABEL"
assert_not_contains "not reported as a missing result" "$OUTPUT" "no ui result"
unset STUB_HOOK_SKIP

hook_case hook_exit_3_on_every_device_skips_the_run
one_phone
STUB_HOOK_SKIP="FAKE0001"; export STUB_HOOK_SKIP
run_wrapper
assert_eq "every device skipped" 3 "$RC"
assert_no_file "gradle not started" "$STUB_DIR/gradle.log"
unset STUB_HOOK_SKIP

hook_case hook_failure_and_skip_together_fail
two_phones
STUB_HOOK_FAIL="FAKE0001"; STUB_HOOK_SKIP="FAKE0002"; export STUB_HOOK_FAIL STUB_HOOK_SKIP
run_wrapper
assert_eq "one failed, one skipped" 1 "$RC"
assert_no_file "gradle not started" "$STUB_DIR/gradle.log"
unset STUB_HOOK_FAIL STUB_HOOK_SKIP

# Not run when nothing is measured
hook_case hook_not_run_for_help
one_phone
run_wrapper -h
assert_no_file "help runs no hook" "$STUB_DIR/hook.log"
run_wrapper --threshold 2
assert_eq "validation failure exit" 2 "$RC"
assert_no_file "validation failure runs no hook" "$STUB_DIR/hook.log"

hook_case hook_not_run_without_a_device
run_wrapper
assert_eq "no device exit" 3 "$RC"
assert_no_file "no device runs no hook" "$STUB_DIR/hook.log"

hook_case hook_not_run_for_a_duplicate_transport
add_device FAKE0001 "Fake Phone 1" arm64-v8a SAME-HW
add_device FAKE0002 "Fake Phone 1" arm64-v8a SAME-HW
run_wrapper
assert_eq "duplicate transport exit" 3 "$RC"
assert_no_file "duplicate transport runs no hook" "$STUB_DIR/hook.log"

# A hook that cannot be run is a wrapper typo: usage error, before adb or Gradle is touched
new_case hook_not_runnable
one_phone
WRAPPER_EXTRA='PRE_RUN_HOOK="'"$CASE_DIR/no such hook"'"'
write_wrapper
run_wrapper
assert_eq "missing hook exit" 2 "$RC"
assert_contains "missing hook named" "$OUTPUT" "PRE_RUN_HOOK is not an executable file or a function"
assert_no_file "missing hook: adb untouched" "$STUB_DIR/adb.log"

# A bare file name is read from ROOT, not from PATH, whatever PATH holds
new_case hook_bare_name_is_read_from_root
one_phone
write_path_hook() {
  printf '#!/bin/sh\necho "from PATH" >>"%s/hook.log"\n' "$STUB_DIR" >"$CASE_DIR/bin/stage-data"
  chmod +x "$CASE_DIR/bin/stage-data"
}
WRAPPER_EXTRA='PRE_RUN_HOOK=stage-data'
write_wrapper
printf '#!/bin/sh\necho "from ROOT" >>"%s/hook.log"\n' "$STUB_DIR" >"$ROOT/stage-data"
chmod +x "$ROOT/stage-data"
run_wrapper
assert_eq "bare hook name exit" 0 "$RC"
assert_eq "bare hook name is read from ROOT" "from ROOT" "$(cat "$STUB_DIR/hook.log" 2>/dev/null)"
rm -f "$STUB_DIR/hook.log"
write_path_hook
run_wrapper
assert_eq "bare hook name: ROOT before PATH" "from ROOT" "$(cat "$STUB_DIR/hook.log" 2>/dev/null)"
rm -f "$STUB_DIR/hook.log" "$STUB_DIR/adb.log"
chmod -x "$ROOT/stage-data"
run_wrapper
assert_eq "bare hook name: not executable in ROOT is a usage error" 2 "$RC"
assert_no_file "bare hook name: PATH's is not run instead" "$STUB_DIR/hook.log"
rm -f "$ROOT/stage-data"
run_wrapper
assert_eq "bare hook name: PATH when ROOT has none" "from PATH" "$(cat "$STUB_DIR/hook.log" 2>/dev/null)"

# A relative path with a directory in it
new_case hook_relative_path_is_read_from_root
one_phone
WRAPPER_EXTRA='PRE_RUN_HOOK=scripts/stage.sh'
write_wrapper
printf '#!/bin/sh\necho "from ROOT" >>"%s/hook.log"\n' "$STUB_DIR" >"$ROOT/scripts/stage.sh"
chmod +x "$ROOT/scripts/stage.sh"
run_wrapper
assert_eq "relative hook path is read from ROOT" "from ROOT" "$(cat "$STUB_DIR/hook.log" 2>/dev/null)"

# A function beats a file of the same name in ROOT
new_case hook_function_before_a_file
one_phone
WRAPPER_EXTRA='stage_it() { echo "function" >>"'"$STUB_DIR"'/hook.log"; }
PRE_RUN_HOOK=stage_it'
write_wrapper
printf '#!/bin/sh\necho "from ROOT" >>"%s/hook.log"\n' "$STUB_DIR" >"$ROOT/stage_it"
chmod +x "$ROOT/stage_it"
run_wrapper
assert_eq "a function beats a file in ROOT" "function" "$(cat "$STUB_DIR/hook.log" 2>/dev/null)"

# A function defined by the wrapper works too (it runs in a subshell)
new_case hook_as_a_function
one_phone
WRAPPER_EXTRA='stage_it() { echo "function hook for $1 on $3" >>"'"$STUB_DIR"'/fn.log"; }
PRE_RUN_HOOK=stage_it'
write_wrapper
run_wrapper
assert_eq "function hook exit" 0 "$RC"
assert_eq "function hook ran with the device" "function hook for FAKE0001 on $BASE_LABEL" "$(cat "$STUB_DIR/fn.log")"

# With no hook set the script makes no probe it did not make before
new_case hook_unset_adds_no_adb_calls
one_phone
run_wrapper
assert_not_contains "no staging" "$(cat "$STUB_DIR/adb.log")" "staged"
assert_not_contains "help mentions no hook" "$(run_wrapper -h; echo "$OUTPUT")" "pre-run hook"

echo "device-script tests: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
