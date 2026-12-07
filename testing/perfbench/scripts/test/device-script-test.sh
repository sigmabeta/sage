#!/usr/bin/env bash
#
# device-script-test.sh — tests for scripts/device-common.sh without a phone or a build.
#
# Runs a wrapper (written here, the way an app writes its own) against stub `adb` and `gradlew`
# commands in a throwaway app root, with the real `jq`, under /bin/bash — macOS's is 3.2, which is
# the oldest this script has to run on. All devices and serials are fake.
#
# Two kinds of check:
#   golden   whole transcripts: exit code, output, and the files left behind must equal
#            golden/<case>.txt, so a drift in a per-device line, a final line, an exit code, a file
#            name or a location fails here.
#   direct   single behaviours (single Scenario, iterations, wrapper variables, the pre-run hook),
#            asserted in place.
#
# Usage: device-script-test.sh                        run every check
#        DEVICE_COMMON_UNDER_TEST=<file> ...         run against another copy of the script
#        UPDATE_GOLDEN=1 device-script-test.sh        rewrite golden/ from the script under test, then
#                                                     review every changed file before committing it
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
  CASE_DIR="$TMP/$CASE"
  ROOT="$CASE_DIR/app"
  export STUB_DIR="$CASE_DIR/stub"
  mkdir -p "$ROOT/scripts/benchmark" "$STUB_DIR/dev" "$CASE_DIR/bin"
  : >"$STUB_DIR/devices"
  cp "$HERE/stubs/adb" "$CASE_DIR/bin/adb"
  cp "$HERE/stubs/gradlew" "$ROOT/gradlew"
  chmod +x "$CASE_DIR/bin/adb" "$ROOT/gradlew"
  export STUB_ADDITIONAL_OUT="$ROOT/benchmark/build/outputs/connected_android_test_additional_output"
  export STUB_AXIS=ui
  unset STUB_RESULT_SERIALS STUB_REFUSE_SERIALS STUB_BENCH_RC STUB_FAIL_SERIALS STUB_FAIL_TEXT
  write_wrapper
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
  (cd "$CASE_DIR" && find app/build app/benchmark -type f 2>/dev/null | LC_ALL=C sort)
}

# record_step <label> <args…> — golden transcript of one invocation.
TRANSCRIPT=""
record_step() {
  local label="$1"
  shift
  run_wrapper "$@"
  TRANSCRIPT="$TRANSCRIPT=== $label: ${*:-(no args)}"$'\n'"exit: $RC"$'\n'"$OUTPUT"$'\n'"--- files"$'\n'"$(files_listing)"$'\n\n'
}

# golden_check — compare (or, with UPDATE_GOLDEN=1, write) the transcript for this case.
golden_check() {
  local file="$GOLDEN/$CASE.txt"
  if [ -n "${UPDATE_GOLDEN:-}" ]; then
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
FAKE2_LABEL="Fake_Phone_2-armeabi-v7a"

# =============================================================================
# golden cases: whole transcripts
# =============================================================================
new_case no_device
record_step run
golden_check

new_case duplicate_transport
add_device FAKE0001 "Fake Phone 1" arm64-v8a SAME-HW
add_device FAKE0002 "Fake Phone 1" arm64-v8a SAME-HW
record_step run
golden_check

new_case measured
two_phones
record_step run
golden_check

new_case partial_results
two_phones
STUB_RESULT_SERIALS="FAKE0001"
STUB_REFUSE_SERIALS="FAKE0002"
export STUB_RESULT_SERIALS STUB_REFUSE_SERIALS
record_step run
golden_check

new_case bench_task_fails_results_kept
one_phone
STUB_BENCH_RC=1; export STUB_BENCH_RC
record_step run
golden_check

new_case usage_errors
one_phone
record_step record --record
record_step record-runs --record-runs 3
record_step threshold --threshold 0.9
record_step unknown-option --frobnicate
record_step stray-argument stray
golden_check

# Rewriting goldens runs only the cases above.
if [ -n "${UPDATE_GOLDEN:-}" ]; then exit 0; fi

# =============================================================================
# direct checks
# =============================================================================

# -- one line per measured device, and nothing but the benchmark task runs ----
new_case measured_lines
two_phones
run_wrapper
assert_eq "measured exit" 0 "$RC"
assert_eq "one measured line per device" "$BASE_LABEL $FAKE2_LABEL" \
  "$(printf '%s\n' "$OUTPUT" | sed -n -E 's/^[[:space:]]*([^[:space:]]+)[[:space:]]+measured[[:space:]]*$/\1/p' | tr '\n' ' ' | sed 's/ $//')"
assert_eq "only the benchmark task ran" 1 "$(grep -c . "$STUB_DIR/gradle.log")"
assert_eq "only result documents are kept" \
  "$BASE_LABEL/results-ui.json $FAKE2_LABEL/results-ui.json" \
  "$(cd "$ROOT/build/perfbench-device/ui/current" && find . -type f | sed 's#^\./##' | LC_ALL=C sort | tr '\n' ' ' | sed 's/ $//')"
assert_contains "final line" "$OUTPUT" "measured the ui axis on 2 device(s)"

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

new_case iterations_flag
one_phone
run_wrapper --iterations 9
assert_contains "iterations 9" "$(cat "$STUB_DIR/gradle.log")" "perfbench.iterations=9"
run_wrapper --iterations=0
assert_eq "iterations 0 is usage" 2 "$RC"
run_wrapper --iterations x
assert_eq "iterations x is usage" 2 "$RC"

# -- a single scenario never touches the full run's artifacts -----------------
new_case single_scenario
one_phone
run_wrapper
assert_eq "full run exit" 0 "$RC"
CUR="$ROOT/build/perfbench-device/ui/current/$BASE_LABEL"
assert_file "full result exists" "$CUR/results-ui.json"
before_sum="$(cat "$CUR/results-ui.json" "$ROOT/build/perfbench-device/ui/last-run.log" | cksum)"
run_wrapper --scenario home_scroll --iterations 3
assert_eq "scenario exit" 0 "$RC"
assert_contains "says the full run is untouched" "$OUTPUT" "the last full run's results are untouched"
assert_contains "scenario arg" "$(cat "$STUB_DIR/gradle.log")" \
  "-Pandroid.testInstrumentationRunnerArguments.net.sigmabeta.sage.perfbench.scenario=home_scroll"
assert_contains "iterations with scenario" "$(cat "$STUB_DIR/gradle.log")" "perfbench.iterations=3"
after_sum="$(cat "$CUR/results-ui.json" "$ROOT/build/perfbench-device/ui/last-run.log" | cksum)"
assert_eq "full run's result and log unchanged" "$before_sum" "$after_sum"
SC="$ROOT/build/perfbench-device/ui/scenario-home_scroll"
assert_file "scenario result" "$SC/current/$BASE_LABEL/results-ui.json"
assert_file "scenario log" "$SC/last-run.log"
assert_contains "scenario output path" "$OUTPUT" "measured scenario home_scroll → <CASE>/app/build/perfbench-device/ui/scenario-home_scroll/current/$BASE_LABEL/results-ui.json"

new_case single_scenario_writes_only_its_own_dir
one_phone
run_wrapper --scenario only_one
assert_eq "scenario alone exit" 0 "$RC"
assert_no_file "no full-run current/ from a scenario run" "$ROOT/build/perfbench-device/ui/current"

new_case single_scenario_no_result
add_device FAKE0001 "Fake Phone 1" arm64-v8a
run_wrapper --scenario nope
assert_eq "scenario with no document fails" 1 "$RC"
assert_contains "names the phone" "$OUTPUT" "Fake_Phone_1-arm64-v8a: no ui result"

new_case scenario_usage
one_phone
run_wrapper --scenario 'a b'
assert_eq "scenario id with a space" 2 "$RC"
run_wrapper --scenario
assert_eq "--scenario without a value" 2 "$RC"
run_wrapper --scenario=x_1.y
assert_eq "--scenario= form" 0 "$RC"
assert_contains "scenario= value used" "$(cat "$STUB_DIR/gradle.log")" "perfbench.scenario=x_1.y"

# -- the wrapper variables -----------------------------------------------------
# A wrapper written for an earlier version of this script may still set variables it no longer
# reads (even with values that version refused). They are ignored: the run is unchanged.
new_case old_wrapper_variables_are_ignored
one_phone
WRAPPER_EXTRA='CLI_TASK=":tools:perfbench:run"
BASELINE_ENV_VAR="NOT A NAME"'
write_wrapper
run_wrapper
assert_eq "old wrapper variables exit" 0 "$RC"
assert_contains "old wrapper still measures" "$OUTPUT" "measured the ui axis on 1 device(s)"
assert_eq "old wrapper: only the benchmark task ran" 1 "$(grep -c . "$STUB_DIR/gradle.log")"
assert_eq "old wrapper: nothing written outside app/build/perfbench-device" "" \
  "$(cd "$ROOT/build" && find . -mindepth 1 -maxdepth 1 ! -name perfbench-device)"

new_case ADDITIONAL_OUT_absolute
one_phone
WRAPPER_EXTRA='ADDITIONAL_OUT="'"$STUB_ADDITIONAL_OUT"'"'
write_wrapper
run_wrapper
assert_eq "absolute ADDITIONAL_OUT exit" 0 "$RC"
assert_file "absolute ADDITIONAL_OUT result kept" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"

# ROOT is the wrapper's, not the script's location: the wrapper sources the script from outside ROOT
# (COMMON is not under the app root in these tests) and everything still lands under ROOT.
new_case root_is_the_wrappers
one_phone
run_wrapper
assert_file "artifacts under the wrapper's ROOT" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
assert_no_file "nothing written beside the SAGE script" "$(dirname "$COMMON")/build"

# Each required variable is named when missing, and the run exits 2 before touching adb or Gradle.
for var in AXIS TEST_CLASS; do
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

# ROOT may be unset (it defaults), but a ROOT that is not a directory is still a usage error.
new_case root_not_a_directory
one_phone
WRAPPER_EXTRA='ROOT="/nonexistent/app"'
write_wrapper
run_wrapper
assert_eq "ROOT that is not a directory exits 2" 2 "$RC"
assert_contains "…and names ROOT" "$OUTPUT" "ROOT is not a directory"
assert_no_file "…before adb" "$STUB_DIR/adb.log"
assert_no_file "…before Gradle" "$STUB_DIR/gradle.log"

# A wrapper that still spells BENCHMARK_TASK out keeps it: the default never overrides a value.
new_case BENCHMARK_TASK_override
one_phone
WRAPPER_EXTRA='BENCHMARK_TASK=":other:connectedBenchmarkAndroidTest"'
write_wrapper
run_wrapper
assert_eq "BENCHMARK_TASK override exit" 0 "$RC"
assert_contains "BENCHMARK_TASK override wins" "$(cat "$STUB_DIR/gradle.log")" ":other:connectedBenchmarkAndroidTest"
assert_not_contains "the default task is not run too" "$(cat "$STUB_DIR/gradle.log")" ":benchmark:connectedBenchmarkAndroidTest"

# ---- the minimal wrapper ---------------------------------------------------
# The wrapper the README documents, taken straight out of the README so the documented text is what
# runs: only AXIS, TEST_CLASS, the source line and the entry point. ROOT, BENCHMARK_TASK and
# ADDITIONAL_OUT come from device-common.sh. It sources <app>/sage/…, so the case needs that layout.
DOC="$(cd "$HERE/../.." && pwd)/README.md"
minimal_wrapper_snippet() {
  awk '/<!-- minimal-wrapper:start -->/ {on=1; next} /<!-- minimal-wrapper:end -->/ {on=0} on && !/^```/' "$DOC"
}
write_minimal_wrapper() {
  mkdir -p "$ROOT/sage/testing/perfbench/scripts"
  cp "$COMMON" "$ROOT/sage/testing/perfbench/scripts/device-common.sh"
  minimal_wrapper_snippet >"$ROOT/scripts/benchmark/device-ui.sh"
  chmod +x "$ROOT/scripts/benchmark/device-ui.sh"
}

new_case minimal_wrapper_defaults
one_phone
write_minimal_wrapper
run_wrapper
assert_eq "minimal wrapper exit" 0 "$RC"
assert_contains "minimal wrapper runs the default benchmark task" "$(cat "$STUB_DIR/gradle.log")" \
  ":benchmark:connectedBenchmarkAndroidTest"
assert_contains "minimal wrapper passes its test class" "$(cat "$STUB_DIR/gradle.log")" \
  "-Pandroid.testInstrumentationRunnerArguments.class=com.example.app.benchmark.UiScrollBenchmark"
assert_file "minimal wrapper: ROOT defaulted to the app root, results kept" \
  "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
assert_contains "minimal wrapper measures" "$OUTPUT" "measured the ui axis on 1 device(s)"
assert_no_file "minimal wrapper writes nothing beside the SAGE script" "$ROOT/sage/build"

# A farm runner recognises SAGE's harness by the wrapper's source line; both the minimal wrapper
# and the full one the apps write today must match its pattern (POSIX ERE form of its regex).
FARM_SOURCE_RE='^[[:blank:]]*(source|\.)[[:blank:]]+["'\'']?[^[:space:]]*sage/testing/perfbench/scripts/device-common\.sh'
new_case source_line_is_recognised
one_phone
# The wrapper the apps have today: the same variables, with a literal $ROOT/sage/… source line.
sed 's#^source .*#source "$ROOT/sage/testing/perfbench/scripts/device-common.sh"#' \
  "$ROOT/scripts/benchmark/device-ui.sh" >"$CASE_DIR/full-wrapper.sh"
if grep -Eq "$FARM_SOURCE_RE" "$CASE_DIR/full-wrapper.sh"; then ok; else
  bad "the full wrapper's source line does not match the farm runner's pattern"
fi
write_minimal_wrapper
if grep -Eq "$FARM_SOURCE_RE" "$ROOT/scripts/benchmark/device-ui.sh"; then ok; else
  bad "the minimal wrapper's source line does not match the farm runner's pattern"
fi

# -- a failing test names itself; the "charge and unlock" advice is only for device-state causes ---
# A failing instrumentation test writes no message file, only a JUnit XML in androidTest-results.
CAUSE="java.lang.IllegalStateException: no frames recorded for FAKE0002"
new_case failing_test_is_named
two_phones
STUB_RESULT_SERIALS="FAKE0001"; STUB_FAIL_SERIALS="FAKE0002"; export STUB_RESULT_SERIALS STUB_FAIL_SERIALS
run_wrapper
assert_eq "failing test exit" 1 "$RC"
assert_contains "the failure is in that device's flag" "$OUTPUT" \
  "flag: $FAKE2_LABEL: no ui result — homeScroll: $CAUSE"
assert_eq "one line, no stack trace" 0 "$(printf '%s\n' "$OUTPUT" | grep -c 'at com.example.Fake')"
assert_contains "a device that measured is unaffected" "$OUTPUT" "$BASE_LABEL"
assert_not_contains "measured device is not flagged" "$OUTPUT" "$BASE_LABEL: no ui result"
assert_file "measured device kept" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
assert_not_contains "no charge-and-unlock advice for a test failure" "$OUTPUT" "charge and unlock"
assert_contains "neutral hint instead" "$OUTPUT" "see the flags above"

new_case failing_tests_do_not_cross_models
two_phones
STUB_RESULT_SERIALS=""; STUB_FAIL_SERIALS="FAKE0001 FAKE0002"; export STUB_RESULT_SERIALS STUB_FAIL_SERIALS
run_wrapper
assert_contains "phone 1 has its own cause" "$OUTPUT" "$BASE_LABEL: no ui result — homeScroll: java.lang.IllegalStateException: no frames recorded for FAKE0001"
assert_contains "phone 2 has its own cause" "$OUTPUT" "$FAKE2_LABEL: no ui result — homeScroll: java.lang.IllegalStateException: no frames recorded for FAKE0002"

new_case failing_tests_same_model_told_apart_by_device_property
add_device FAKE0001 "Fake Phone 1" arm64-v8a
add_device FAKE0002 "Fake Phone 1" arm64-v8a
STUB_RESULT_SERIALS=""; STUB_FAIL_SERIALS="FAKE0002"; export STUB_RESULT_SERIALS STUB_FAIL_SERIALS
# Same model, so same file name: the second write wins, and its device property names FAKE0002.
run_wrapper
assert_contains "the device named in the XML gets the cause" "$OUTPUT" "no ui result — homeScroll: java.lang.IllegalStateException: no frames recorded for FAKE0002"
assert_eq "the cause is given to one device only" 1 "$(printf '%s\n' "$OUTPUT" | grep -c 'no ui result — homeScroll')"
assert_eq "FAKE0001 (first flag) has none, FAKE0002 (second) has it" "no document for this device|homeScroll" \
  "$(printf '%s\n' "$OUTPUT" | grep '^flag:' | sed -n -E 's/.*(no document for this device|homeScroll).*/\1/p' | tr '\n' '|' | sed 's/|$//')"
assert_contains "the other device has no known cause" "$OUTPUT" "no document for this device"
assert_contains "an unexplained device keeps the generic advice" "$OUTPUT" "charge and unlock"

new_case generic_hint_only_without_a_cause
two_phones
STUB_RESULT_SERIALS=""; STUB_REFUSE_SERIALS="FAKE0001"; STUB_FAIL_SERIALS="FAKE0002"
export STUB_RESULT_SERIALS STUB_REFUSE_SERIALS STUB_FAIL_SERIALS
run_wrapper
assert_contains "a battery refusal keeps the advice" "$OUTPUT" "charge and unlock"
new_case test_failure_with_no_xml_keeps_generic_advice
one_phone
STUB_RESULT_SERIALS=""; export STUB_RESULT_SERIALS
run_wrapper
assert_contains "no cause" "$OUTPUT" "no document for this device"
assert_contains "advice for an unexplained device" "$OUTPUT" "charge and unlock"

# A stale XML from an earlier run is cleared before the run starts, so it is never read: the
# run writes none, and the earlier file's failure must not appear.
new_case stale_xml_is_not_used
one_phone
STUB_RESULT_SERIALS=""; export STUB_RESULT_SERIALS
STALE="$(dirname "$STUB_ADDITIONAL_OUT")/androidTest-results/connected/benchmark"
mkdir -p "$STALE"
printf '<testcase name="old">\n<failure>java.lang.Error: stale cause</failure>\n</testcase>\n' >"$STALE/TEST-Fake Phone 1 - 13.xml"
run_wrapper
assert_not_contains "stale XML not used" "$OUTPUT" "stale cause"
assert_no_file "stale XML removed" "$STALE/TEST-Fake Phone 1 - 13.xml"

# -- help documents the options -------------------------------------------------
new_case help
run_wrapper -h
assert_eq "help exit" 0 "$RC"
assert_contains "help --scenario" "$OUTPUT" "--scenario <id>"
assert_contains "help --iterations" "$OUTPUT" "--iterations <n>"
assert_not_contains "help has no --record" "$OUTPUT" "--record"
assert_not_contains "help has no --threshold" "$OUTPUT" "--threshold"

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

hook_case hook_failure_aborts_only_that_device
two_phones
STUB_HOOK_FAIL="FAKE0002"; export STUB_HOOK_FAIL
run_wrapper
assert_eq "hook failure fails the run" 1 "$RC"
assert_contains "hook failure is reported with the device" "$OUTPUT" "$FAKE2_LABEL: pre-run hook failed (exit 1)"
assert_contains "hook's own message is kept" "$OUTPUT" "hook says no for FAKE0002"
assert_contains "the verdict names it" "$OUTPUT" "pre-run hook failed on $FAKE2_LABEL"
assert_file "the other device is measured" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
assert_contains "the other device has its measured line" "$OUTPUT" "$BASE_LABEL"
assert_no_file "no result for the failed device" "$ROOT/build/perfbench-device/ui/current/$FAKE2_LABEL"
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
run_wrapper
assert_eq "a skipped device is not a failure" 0 "$RC"
assert_contains "the skip is flagged" "$OUTPUT" "$FAKE2_LABEL: skipped by the pre-run hook (exit 3)"
assert_contains "the final line is flagged" "$OUTPUT" "flagged: measured the ui axis on 1 device(s)"
assert_file "the other device is measured" "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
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
run_wrapper --iterations 0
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
