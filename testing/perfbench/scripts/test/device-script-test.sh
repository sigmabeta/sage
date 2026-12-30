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
#   direct   single behaviours (single Scenario, iterations, wrapper variables, the pre-run hook, the
#            one-phone modes), asserted in place.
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

# Run the harness's real-time waits at the shortest length that keeps their bounds meaningful here, so
# the timeout cases don't wait 8 or 20 seconds each. The defaults a real phone gets are unchanged.
export SAGE_DEVICE_TEST_POLL_INTERVAL=0.05
export SAGE_DEVICE_TEST_LOGCAT_SETTLE=0.05
export SAGE_DEVICE_TEST_PHONE_LIMIT=4
export SAGE_DEVICE_TEST_INTERRUPT_LIMIT=4
export SAGE_DEVICE_TEST_ROTATION_LIMIT=2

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
  unset STUB_RESULT_SERIALS STUB_REFUSE_SERIALS STUB_BENCH_RC STUB_FAIL_SERIALS STUB_FAIL_TEXT STUB_ZERO_TEST_SERIALS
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

# run_wrapper_within <seconds> <args…>: like run_wrapper, but kills the wrapper's process group if it
# takes longer, so a hang fails the case instead of the whole test run. RC is 124 on timeout.
run_wrapper_within() {
  local limit="$1" log="$CASE_DIR/out.log" began=$SECONDS pid
  shift
  : >"$log"
  set -m
  (cd "$CASE_DIR" && PATH="$CASE_DIR/bin:$PATH" exec /bin/bash "$ROOT/scripts/benchmark/device-ui.sh" "$@" \
    2>&1 </dev/null) >"$log" 2>&1 &
  pid=$!
  set +m
  while kill -0 "$pid" 2>/dev/null; do
    if [ $((SECONDS - began)) -ge "$limit" ]; then
      kill -TERM -- "-$pid" 2>/dev/null
      sleep 0.2
      kill -KILL -- "-$pid" 2>/dev/null
      wait "$pid" 2>/dev/null
      RC=124
      OUTPUT="$(sed "s#$CASE_DIR#<CASE>#g" "$log")"
      return 0
    fi
    sleep 0.1
  done
  wait "$pid"
  RC=$?
  OUTPUT="$(sed "s#$CASE_DIR#<CASE>#g" "$log")"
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

leftovers_for() { # a leftover wrapper script, recording, trace server and stale trace file
  touch "$STUB_DIR/dev/$1/leftover_wrapper" "$STUB_DIR/dev/$1/leftover_recording" \
    "$STUB_DIR/dev/$1/leftover_server" "$STUB_DIR/dev/$1/leftover_trace"
}
one_phone() { add_device FAKE0001 "Fake Phone 1" arm64-v8a; STUB_RESULT_SERIALS="FAKE0001"; export STUB_RESULT_SERIALS; }
two_phones() {
  add_device FAKE0001 "Fake Phone 1" arm64-v8a
  add_device FAKE0002 "Fake Phone 2" armeabi-v7a
  STUB_RESULT_SERIALS="FAKE0001 FAKE0002"; export STUB_RESULT_SERIALS
}

BASE_LABEL="Fake_Phone_1-arm64-v8a"
FAKE2_LABEL="Fake_Phone_2-armeabi-v7a"
SPACE_SERIAL="adb-GCC1WE0421860PE7-y5Wz2g (2)._adb-tls-connect._tcp"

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

new_case duplicate_transport_with_space_in_serial
add_device "adb-GCC1WE0421860PE7-y5Wz2g._adb-tls-connect._tcp" "Fake Phone 1" arm64-v8a SAME-HW
add_device "$SPACE_SERIAL" "Fake Phone 1" arm64-v8a SAME-HW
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

# -- cleaning up what an interrupted earlier run left on a phone -----------------
new_case full_run_cleans_leftovers_before_measuring
one_phone
leftovers_for FAKE0001
run_wrapper
assert_eq "full run with leftovers exit" 0 "$RC"
assert_contains "full run says what it cleaned up" "$OUTPUT" \
  "==> Cleaned up leftovers on $BASE_LABEL (FAKE0001): leftover wrapper script, leftover trace recording, leftover trace server, stale trace_output.pb"
assert_eq "cleanup happens before measuring" "cleanup-before-measuring" \
  "$(printf '%s\n' "$OUTPUT" | awk '
    /^==> Cleaned up leftovers / && !cleanup { cleanup = NR }
    /^==> Running / && !running { running = NR }
    END { print (cleanup && running && cleanup < running) ? "cleanup-before-measuring" : "wrong order" }
  ')"
for leftover in wrapper recording server trace; do
  assert_no_file "full run removed leftover $leftover" "$STUB_DIR/dev/FAKE0001/leftover_$leftover"
done
assert_file "full run measures after cleanup" \
  "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"
assert_contains "cleanup deletes the benchmark trace" "$(cat "$STUB_DIR/adb.log")" \
  "rm -f /data/misc/perfetto-traces/trace_output.pb"
assert_not_contains "cleanup leaves system tracing alone" "$(cat "$STUB_DIR/adb.log")" "traced_probes"

new_case clean_device_has_nothing_to_clean
one_phone
run_wrapper
assert_eq "clean device exit" 0 "$RC"
assert_not_contains "clean device says nothing about cleanup" "$OUTPUT" "Cleaned up leftovers"
assert_contains "clean device measures as before" "$OUTPUT" "measured the ui axis on 1 device(s)"

new_case cleanup_failure_does_not_stop_the_run
one_phone
echo "rm: /data/misc/perfetto-traces/trace_output.pb: Read-only file system" \
  >"$STUB_DIR/dev/FAKE0001/cleanup_error"
run_wrapper
assert_eq "full run with a failing cleanup exit" 0 "$RC"
assert_contains "full run with a failing cleanup still measures" "$OUTPUT" \
  "measured the ui axis on 1 device(s)"
assert_file "full run with a failing cleanup keeps its result" \
  "$ROOT/build/perfbench-device/ui/current/$BASE_LABEL/results-ui.json"

new_case stalled_cleanup_does_not_stop_the_run
one_phone
echo 'echo recording' >"$STUB_DIR/dev/FAKE0001/hang"
TOOK=$SECONDS
run_wrapper
TOOK=$((SECONDS - TOOK))
assert_eq "full run with a stalled cleanup exit" 0 "$RC"
if [ "$TOOK" -lt 15 ]; then ok; else bad "full run with a stalled cleanup: took $TOOK s"; fi
assert_contains "full run with a stalled cleanup names the phone" "$OUTPUT" \
  "flag: FAKE0001 did not answer in time while cleaning up leftovers"
assert_contains "full run with a stalled cleanup still measures" "$OUTPUT" "measured the ui axis on 1 device(s)"

# A phone whose adb stops answering while it is made ready must not hang the run; it gets the outcome of
# any unusable phone (no result, the run fails).
new_case stalled_ready_phone_does_not_hang
one_phone
STUB_RESULT_SERIALS=""; export STUB_RESULT_SERIALS
echo 'KEYCODE_WAKEUP' >"$STUB_DIR/dev/FAKE0001/hang"
TOOK=$SECONDS
run_wrapper_within 12
TOOK=$((SECONDS - TOOK))
assert_eq "full run with a stalled phone exit" 1 "$RC"
if [ "$TOOK" -lt 12 ]; then ok; else bad "full run with a stalled phone: took $TOOK s"; fi
assert_contains "stalled phone is named" "$OUTPUT" "FAKE0001 did not answer in time"
assert_contains "stalled phone: no result flag" "$OUTPUT" "flag: $BASE_LABEL: no ui result"
assert_contains "stalled phone: the verdict" "$OUTPUT" "x no ui result from $BASE_LABEL"

# The same limit applies to --serial: a phone that stalls while being made ready is named and the run
# goes on within the limit.
new_case serial_stalled_ready_phone_does_not_hang
one_phone
run_wrapper --prepare
: >"$STUB_DIR/adb.log"
rm -f "$STUB_DIR/gradle.log"
echo 'KEYCODE_WAKEUP' >"$STUB_DIR/dev/FAKE0001/hang"
TOOK=$SECONDS
run_wrapper_within 12 --serial FAKE0001
TOOK=$((SECONDS - TOOK))
assert_eq "serial with a stalled phone exit" 0 "$RC"
if [ "$TOOK" -lt 12 ]; then ok; else bad "serial with a stalled phone: took $TOOK s"; fi
assert_contains "serial stalled phone is named" "$OUTPUT" "warning: $BASE_LABEL did not answer in time while being made ready"
assert_contains "serial stalled phone is in its run log" \
  "$(cat "$ROOT/build/perfbench-device/ui/devices/FAKE0001/run.log")" \
  "warning: $BASE_LABEL did not answer in time while being made ready"

# A UI test that has just ended has the phone restore its rotation a moment later, which would undo a lock
# taken before that.
new_case rotation_is_locked_after_a_pending_restore
one_phone
echo 2 >"$STUB_DIR/dev/FAKE0001/rotation_note"
run_wrapper
assert_eq "pending rotation restore exit" 0 "$RC"
assert_eq "the lock waits for the restore" "get get get put put" \
  "$(grep -oE 'settings (get global sage_uitest_own_rotation|put system [a-z]+_rotation 0)' "$STUB_DIR/adb.log" |
    awk '{ printf "%s%s", (NR > 1 ? " " : ""), $2 }')"
assert_not_contains "a restore that came in time is not reported" "$OUTPUT" "rotation"

# A note nobody will act on, such as one from before a reboot, must not hold the run up.
new_case rotation_is_locked_despite_a_note_that_stays
one_phone
echo 100000 >"$STUB_DIR/dev/FAKE0001/rotation_note"
TOOK=$SECONDS
run_wrapper
TOOK=$((SECONDS - TOOK))
assert_eq "stale rotation note exit" 0 "$RC"
if [ "$TOOK" -lt 12 ]; then ok; else bad "stale rotation note: took $TOOK s"; fi
assert_contains "stale rotation note is reported" "$OUTPUT" "FAKE0001: a UI test's rotation is still to be restored"
assert_not_contains "stale rotation note is no stall" "$OUTPUT" "did not answer in time"
assert_contains "stale rotation note: the phone is locked" "$(cat "$STUB_DIR/adb.log")" \
  "settings put system user_rotation 0"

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

# Only a --serial run knows the test package; a value the caller happens to have must not narrow the cleanup.
new_case an_inherited_test_package_is_ignored
one_phone
export TEST_PACKAGE=com.example.other
run_wrapper
unset TEST_PACKAGE
assert_eq "inherited TEST_PACKAGE exit" 0 "$RC"
assert_contains "inherited TEST_PACKAGE: any wrapper script is stopped" "$(cat "$STUB_DIR/adb.log")" "pkill -f '[t]emporaryScript_'"
assert_not_contains "inherited TEST_PACKAGE: not used" "$(cat "$STUB_DIR/adb.log")" "com.example.other"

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

# A JUnit file with zero tests (an APK that did not install, or a filter that matched nothing) is
# not an unexplained device-state failure, so it reports its cause without "charge and unlock".
new_case zero_test_xml_reports_no_test_ran
one_phone
STUB_RESULT_SERIALS=""; STUB_ZERO_TEST_SERIALS="FAKE0001"; export STUB_RESULT_SERIALS STUB_ZERO_TEST_SERIALS
run_wrapper
assert_eq "zero-test exit" 1 "$RC"
assert_contains "zero-test cause in the flag" "$OUTPUT" \
  "flag: $BASE_LABEL: no ui result — no test ran; the test APK may not have installed"
assert_not_contains "no charge-and-unlock advice for zero tests" "$OUTPUT" "charge and unlock"
assert_contains "neutral hint for zero tests" "$OUTPUT" "see the flags above"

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

# A serial whose adb name has a space (an mDNS name already taken gains a " (2)" suffix) is
# still one device: counted, listed unambiguously, prepared by the hook and measured.
hook_case serial_with_space_is_counted_prepared_and_measured
add_device FAKE0001 "Fake Phone 1" arm64-v8a
add_device "$SPACE_SERIAL" "Fake Phone 2" armeabi-v7a
printf '%s\n' FAKE0001 "$SPACE_SERIAL" >"$STUB_DIR/result_serials"
run_wrapper
assert_eq "serial with a space exit" 0 "$RC"
assert_contains "serial with a space is counted and listed" "$OUTPUT" \
  "On-device ui benchmark — 2 device(s): FAKE0001, $SPACE_SERIAL"
assert_contains "serial with a space reaches the hook" "$(cat "$STUB_DIR/hook.log")" \
  "args=[$SPACE_SERIAL|ui|$FAKE2_LABEL|"
assert_contains "serial with a space is measured" "$OUTPUT" "$FAKE2_LABEL"
assert_file "serial with a space keeps its result" \
  "$ROOT/build/perfbench-device/ui/current/$FAKE2_LABEL/results-ui.json"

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

# =============================================================================
# one phone at a time: --prepare builds the bundle, --serial measures from it
# =============================================================================
BUNDLE_DIR="build/perfbench-device/bundle"
# bundled_case <name>: two phones and a prepared bundle, with both logs empty.
bundled_case() {
  new_case "$1"
  two_phones
  run_wrapper --prepare
  : >"$STUB_DIR/adb.log"
  rm -f "$STUB_DIR/gradle.log"
}
phone_dir() { echo "$ROOT/build/perfbench-device/ui/devices/$1"; }
# instrumentation <serial>: that phone's `am instrument` prints stdin.
instrumentation() { cat >"$STUB_DIR/dev/$1/instrumentation"; }
status() { printf 'INSTRUMENTATION_STATUS: class=com.example.B\nINSTRUMENTATION_STATUS: numtests=%s\nINSTRUMENTATION_STATUS: test=%s\n' "$1" "$2"; }
started() { status "$1" "$2"; echo "INSTRUMENTATION_STATUS_CODE: 1"; }

new_case per_device_marker
if grep -qx 'PERFBENCH_PER_DEVICE=1' "$COMMON"; then ok; else bad "the marker line a runner looks for is missing"; fi

new_case prepare_builds_the_bundle_only
two_phones
mkdir -p "$ROOT/$BUNDLE_DIR"
echo old >"$ROOT/$BUNDLE_DIR/old.apk"
run_wrapper --prepare
assert_eq "prepare exit" 0 "$RC"
assert_eq "prepare runs the export task beside BENCHMARK_TASK" \
  "gradlew --console=plain :benchmark:exportBenchmarkDeviceBundle --into $ROOT/$BUNDLE_DIR" "$(cat "$STUB_DIR/gradle.log")"
assert_file "prepare writes the bundle" "$ROOT/$BUNDLE_DIR/bundle.json"
assert_no_file "prepare replaces an earlier bundle" "$ROOT/$BUNDLE_DIR/old.apk"
assert_no_file "prepare touches no phone" "$STUB_DIR/adb.log"

new_case prepare_names_the_task_after_the_module_and_variant
one_phone
WRAPPER_EXTRA='BENCHMARK_TASK=":tools:device-bench:connectedFreeBenchmarkAndroidTest"'
write_wrapper
run_wrapper --prepare
assert_contains "prepare in another module" "$(cat "$STUB_DIR/gradle.log")" ":tools:device-bench:exportFreeBenchmarkDeviceBundle "
WRAPPER_EXTRA='BENCHMARK_TASK=":benchmark:measureEverything"'
write_wrapper
run_wrapper --prepare
assert_eq "prepare without a connected task is usage" 2 "$RC"

new_case prepare_failure_leaves_no_bundle
one_phone
run_wrapper --prepare
STUB_EXPORT_RC=1; export STUB_EXPORT_RC
run_wrapper --prepare
unset STUB_EXPORT_RC
assert_eq "failed prepare exit" 1 "$RC"
assert_no_file "a failed prepare leaves no stale bundle" "$ROOT/$BUNDLE_DIR"

hook_case prepare_runs_no_hook
one_phone
run_wrapper --prepare
assert_eq "prepare with a hook exit" 0 "$RC"
assert_no_file "prepare runs no hook" "$STUB_DIR/hook.log"

new_case per_device_usage
one_phone
run_wrapper --serial FAKE0001
assert_eq "--serial with no bundle is usage" 2 "$RC"
assert_contains "…and names the fix" "$OUTPUT" "run scripts/benchmark/device-ui.sh --prepare first"
run_wrapper --prepare --serial FAKE0001
assert_eq "--prepare with --serial is usage" 2 "$RC"
assert_contains "…and names the fix" "$OUTPUT" "run --prepare once, then --serial FAKE0001"
run_wrapper --serial
assert_eq "--serial without a value is usage" 2 "$RC"
run_wrapper --serial=
assert_eq "--serial= without a value is usage" 2 "$RC"
assert_no_file "usage errors run no Gradle" "$STUB_DIR/gradle.log"
assert_no_file "usage errors touch no phone" "$STUB_DIR/adb.log"

bundled_case serial_measures_one_phone
run_wrapper --serial FAKE0001
D="$(phone_dir FAKE0001)"
ADB_LOG="$(cat "$STUB_DIR/adb.log")"
assert_eq "serial exit" 0 "$RC"
assert_eq "serial prints the measured line of a full run" "$BASE_LABEL" \
  "$(printf '%s\n' "$OUTPUT" | sed -n -E 's/^[[:space:]]*([^[:space:]]+)[[:space:]]+measured[[:space:]]*$/\1/p')"
assert_contains "serial final line" "$OUTPUT" "✔ measured the ui axis on 1 device(s) — artifacts in <CASE>/app/build/perfbench-device/ui/devices/FAKE0001/"
assert_eq "serial names the test it started" 1 "$(printf '%s\n' "$OUTPUT" | grep -c 'started homeScroll')"
assert_no_file "serial never runs Gradle" "$STUB_DIR/gradle.log"
assert_eq "every adb call names the phone" "" "$(grep -v '^adb -s FAKE0001 ' "$STUB_DIR/adb.log")"
assert_eq "serial leaves these files" "additional-output/results-ui.json instrumentation.txt logcat.txt results-ui.json run.log" \
  "$(cd "$D" && find . -type f | sed 's#^\./##' | LC_ALL=C sort | tr '\n' ' ' | sed 's/ $//')"
assert_eq "serial writes only its phone's folder and the bundle" "bundle ui/devices/FAKE0001" \
  "$(cd "$ROOT/build/perfbench-device" && find . -type f | sed -E 's#^\./(bundle|ui/devices/[^/]*)/.*#\1#' | sort -u | tr '\n' ' ' | sed 's/ $//')"
assert_contains "the raw output is kept" "$(cat "$D/instrumentation.txt")" "INSTRUMENTATION_CODE: -1"
assert_eq "installs and launches as AGP does, in its order" \
"shell settings put global verifier_verify_adb_installs 0
install --bypass-low-target-sdk-block -t --user 0 --no-streaming $ROOT/$BUNDLE_DIR/app-arm64-v8a.apk
install --bypass-low-target-sdk-block -t -g --user 0 --no-streaming $ROOT/$BUNDLE_DIR/test.apk
shell rm -rf /sdcard/Android/media/com.example.app.macro/additional_test_output
shell mkdir -p /sdcard/Android/media/com.example.app.macro/additional_test_output
shell am instrument -r -w -e example.quoted 'it'\\''s a, b' -e class com.example.app.benchmark.UiScrollBenchmark -e net.sigmabeta.sage.perfbench.iterations 5 -e additionalTestOutputDir /sdcard/Android/media/com.example.app.macro/additional_test_output com.example.app.macro/androidx.test.runner.AndroidJUnitRunner
pull /sdcard/Android/media/com.example.app.macro/additional_test_output $D/additional-output
uninstall com.example.app
uninstall com.example.app.macro" \
  "$(sed 's/^adb -s FAKE0001 //' "$STUB_DIR/adb.log" | sed -n '/verifier_verify/,$p' | grep -vE '^(get-state|logcat |shell getprop |shell date )')"
assert_contains "a leftover app is removed before installing" "${ADB_LOG%%verifier_verify*}" "uninstall com.example.app.macro"
assert_contains "the phone is woken" "$ADB_LOG" "shell input keyevent KEYCODE_WAKEUP"
assert_eq "before installing: both apps are stopped, then what they started, each once" \
"am force-stop com.example.app.macro
am force-stop com.example.app
pkill -f '[/]media/com.example.app.macro/temporaryScript'
pkill -HUP -f '[t]race_output.pb'
pkill -f '[t]race_processor_shell -D'" \
  "$(printf '%s\n' "${ADB_LOG%%verifier_verify*}" | sed -nE "s/^adb -s FAKE0001 shell ((am force-stop|pkill) .*)/\1/p" | sed 's/ >.*//')"

bundled_case serial_cleans_leftovers_on_its_phone_only
leftovers_for FAKE0001
leftovers_for FAKE0002
run_wrapper --serial FAKE0001
assert_eq "serial with leftovers exit" 0 "$RC"
assert_contains "serial says what it cleaned up" "$OUTPUT" \
  "==> Cleaned up leftovers on $BASE_LABEL (FAKE0001): leftover wrapper script, leftover trace recording, leftover trace server, stale trace_output.pb"
assert_contains "serial cleanup is in the run log" "$(cat "$(phone_dir FAKE0001)/run.log")" \
  "Cleaned up leftovers on $BASE_LABEL (FAKE0001)"
assert_not_contains "the other phone is not touched" "$OUTPUT" "$FAKE2_LABEL"
for leftover in wrapper recording server trace; do
  assert_no_file "serial removed leftover $leftover" "$STUB_DIR/dev/FAKE0001/leftover_$leftover"
  assert_file "serial left the other phone's leftover $leftover" "$STUB_DIR/dev/FAKE0002/leftover_$leftover"
done
assert_file "serial measures after cleanup" "$(phone_dir FAKE0001)/results-ui.json"

bundled_case serial_cleanup_failure_does_not_stop_the_run
echo "pkill: Operation not permitted" >"$STUB_DIR/dev/FAKE0001/cleanup_error"
run_wrapper --serial FAKE0001
assert_eq "serial with a failing cleanup exit" 0 "$RC"
assert_contains "serial with a failing cleanup still measures" "$OUTPUT" \
  "measured the ui axis on 1 device(s)"
assert_file "serial with a failing cleanup keeps its result" \
  "$(phone_dir FAKE0001)/results-ui.json"

bundled_case serial_stalled_cleanup_does_not_stop_the_run
echo 'echo recording' >"$STUB_DIR/dev/FAKE0001/hang"
TOOK=$SECONDS
run_wrapper_within 12 --serial FAKE0001
TOOK=$((SECONDS - TOOK))
assert_eq "serial with a stalled cleanup exit" 0 "$RC"
if [ "$TOOK" -lt 12 ]; then ok; else bad "serial with a stalled cleanup: took $TOOK s"; fi
assert_contains "serial with a stalled cleanup names the phone" "$OUTPUT" \
  "warning: $BASE_LABEL did not answer in time while cleaning up leftovers"
assert_contains "serial with a stalled cleanup still measures" "$OUTPUT" \
  "measured the ui axis on 1 device(s)"
assert_file "serial with a stalled cleanup keeps its result" \
  "$(phone_dir FAKE0001)/results-ui.json"

bundled_case serial_follows_the_phone
echo 36 >"$STUB_DIR/dev/FAKE0002/sdk"
run_wrapper --serial=FAKE0002
ADB_LOG="$(cat "$STUB_DIR/adb.log")"
assert_eq "--serial= form exit" 0 "$RC"
assert_contains "a phone no split fits gets the universal APK" "$ADB_LOG" "/app-universal.apk"
assert_contains "Android 15 on: the debug app is set" "$ADB_LOG" "shell am set-debug-app com.example.app.macro"
assert_contains "…and cleared" "$ADB_LOG" "shell am clear-debug-app"
echo 28 >"$STUB_DIR/dev/FAKE0002/sdk"
: >"$STUB_DIR/adb.log"
run_wrapper --serial FAKE0002
ADB_LOG="$(cat "$STUB_DIR/adb.log")"
assert_contains "Android 9: installs without the newer flag" "$ADB_LOG" "install -t --user 0"
assert_not_contains "Android 9: no verifier setting" "$ADB_LOG" "verifier_verify_adb_installs"
assert_contains "Android 9: the output folder an app can write" "$ADB_LOG" "mkdir -p /sdcard/Android/data/com.example.app.macro/files/test_data"

# abi alone names only the 64-bit one; the list also names what else the phone runs.
bundled_case serial_reads_every_abi_of_the_phone
printf 'arm64-v8a,armeabi-v7a,armeabi' >"$STUB_DIR/dev/FAKE0001/abilist"
jq '.appApks = [{file: "app-armeabi-v7a.apk", abi: "armeabi-v7a", versionCode: 7}]' \
  "$ROOT/$BUNDLE_DIR/bundle.json" >"$CASE_DIR/bundle.json" && mv "$CASE_DIR/bundle.json" "$ROOT/$BUNDLE_DIR/bundle.json"
run_wrapper --serial FAKE0001
assert_eq "a 32-bit APK on a 64-bit phone exit" 0 "$RC"
assert_contains "a 64-bit phone gets the 32-bit APK, as with AGP" "$(cat "$STUB_DIR/adb.log")" "/app-armeabi-v7a.apk"
rm "$STUB_DIR/dev/FAKE0001/abilist"
run_wrapper --serial FAKE0001
assert_eq "a phone with no APK of its ABI exit" 1 "$RC"
assert_contains "…says so" "$OUTPUT" "the app has no APK for this phone's ABI"

bundled_case serial_unreadable_phone
touch "$STUB_DIR/dev/FAKE0001/abilist_error"
run_wrapper --serial FAKE0001
assert_eq "unreadable ABI list exit" 1 "$RC"
assert_contains "unreadable ABI list: the reason" "$OUTPUT" "$BASE_LABEL: no ui result — cannot read the phone's ABI list"
: >"$STUB_DIR/dev/FAKE0001/abi"
run_wrapper --serial FAKE0001
assert_eq "unreadable ABI exit" 1 "$RC"
assert_contains "unreadable ABI: the reason" "$OUTPUT" "error: FAKE0001: cannot read its ABI"
: >"$STUB_DIR/dev/FAKE0001/model"
run_wrapper --serial FAKE0001
assert_eq "unreadable model exit" 1 "$RC"
assert_contains "unreadable model: the reason" "$OUTPUT" "error: FAKE0001: cannot read its model"
assert_not_contains "nothing is installed on an unreadable phone" "$(cat "$STUB_DIR/adb.log")" " install "

bundled_case serial_folder_name
add_device "192.168.0.9:5555" "Fake Phone 1" arm64-v8a
run_wrapper --serial 192.168.0.9:5555 --iterations 2
assert_eq "network serial exit" 0 "$RC"
assert_file "a serial's other characters become _" "$(phone_dir 192.168.0.9_5555)/results-ui.json"
assert_contains "--iterations with --serial" "$(cat "$STUB_DIR/adb.log")" "perfbench.iterations 2 "

bundled_case serial_scenario_keeps_the_full_result
run_wrapper --serial FAKE0001
D="$(phone_dir FAKE0001)"
echo kept >"$D/results-ui.json"
run_wrapper --serial FAKE0001 --scenario home_scroll
assert_eq "serial scenario exit" 0 "$RC"
assert_contains "serial scenario argument" "$(cat "$STUB_DIR/adb.log")" "-e net.sigmabeta.sage.perfbench.scenario home_scroll "
assert_contains "serial scenario line" "$OUTPUT" "measured scenario home_scroll → <CASE>/app/build/perfbench-device/ui/devices/FAKE0001/scenario-home_scroll/results-ui.json"
assert_file "serial scenario result" "$D/scenario-home_scroll/results-ui.json"
assert_eq "the phone's full result is untouched" kept "$(cat "$D/results-ui.json")"

bundled_case serial_not_attached
touch "$STUB_DIR/dev/FAKE0002/gone"
run_wrapper --serial FAKE0002
assert_eq "an absent phone is a skip" 3 "$RC"
assert_contains "…that names it" "$OUTPUT" "FAKE0002 is not attached"
run_wrapper --serial FAKE0001
assert_eq "another phone's absence doesn't matter" 0 "$RC"

# -- pass or fail is read from the instrumentation output -----------------------
bundled_case serial_failing_test
touch "$STUB_DIR/dev/FAKE0001/no_document"
{
  started 2 homeScroll
  status 2 homeScroll
  printf 'INSTRUMENTATION_STATUS: stack=java.lang.IllegalStateException: no frames recorded\n\tat com.example.Fake.method(Fake.kt:1)\nINSTRUMENTATION_STATUS_CODE: -2\n'
  started 2 detailScroll
  status 2 detailScroll
  printf 'INSTRUMENTATION_STATUS_CODE: 0\nINSTRUMENTATION_RESULT: stream=\nThere was 1 failure\nINSTRUMENTATION_CODE: -1\n'
} | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_eq "failing test exit" 1 "$RC"
assert_contains "the reason a full run gives" "$OUTPUT" \
  "flag: $BASE_LABEL: no ui result — homeScroll: java.lang.IllegalStateException: no frames recorded"
assert_contains "the verdict a full run gives" "$OUTPUT" "x no ui result from $BASE_LABEL — see the flags above"
assert_eq "only the reason's first line" 0 "$(printf '%s\n' "$OUTPUT" | grep -c 'at com.example.Fake')"

bundled_case serial_failing_test_with_a_document
{ started 1 homeScroll; status 1 homeScroll
  printf 'INSTRUMENTATION_STATUS: stack=java.lang.Error: late\nINSTRUMENTATION_STATUS_CODE: -2\nINSTRUMENTATION_CODE: -1\n'; } | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_eq "a written document is kept, as in a full run" 0 "$RC"
assert_contains "…with a warning that says why" "$OUTPUT" "keeping the result they produced: homeScroll: java.lang.Error: late"

bundled_case serial_ignored_and_assumed_tests_are_not_failures
touch "$STUB_DIR/dev/FAKE0001/no_document"
{ started 2 a; status 2 a; echo "INSTRUMENTATION_STATUS_CODE: -3"
  started 2 b; status 2 b; printf 'INSTRUMENTATION_STATUS: stack=assumed\nINSTRUMENTATION_STATUS_CODE: -4\nINSTRUMENTATION_CODE: -1\n'; } | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_contains "no failing test, no document" "$OUTPUT" "no ui result — the benchmark produced no document for this device"

bundled_case serial_crashed_process
touch "$STUB_DIR/dev/FAKE0001/no_document"
{ started 1 homeScroll
  printf 'INSTRUMENTATION_RESULT: shortMsg=Process crashed.\nINSTRUMENTATION_CODE: 0\n'; } | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_eq "crash exit" 1 "$RC"
assert_contains "crash: the test that ran, and the crash" "$OUTPUT" \
  "no ui result — homeScroll: Test failed with status -1 (Test run failed to complete. Instrumentation run failed due to Process crashed.)"

assert_eq "crash: what the tests left running is ended before the apps go" \
"pull
shell am force-stop com.example.app.macro
shell am force-stop com.example.app
shell pkill -f '[/]media/com.example.app.macro/temporaryScript'
shell pkill -HUP -f '[t]race_output.pb'
shell pkill -f '[t]race_processor_shell -D'
uninstall com.example.app
uninstall com.example.app.macro" \
  "$(sed 's/^adb -s FAKE0001 //; s/^pull .*/pull/' "$STUB_DIR/adb.log" | sed -n '/^pull/,$p' | grep -v '^get-state')"

bundled_case serial_lost_phone
touch "$STUB_DIR/dev/FAKE0001/lost_in_test"
started 1 homeScroll | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_eq "lost phone exit" 1 "$RC"
assert_contains "lost phone: still named by its label" "$OUTPUT" "flag: $BASE_LABEL: no ui result — homeScroll: Test failed with status -1"
assert_contains "lost phone: says so" "$OUTPUT" "Expected 1 tests, received 0) — the phone is no longer attached"

bundled_case serial_instrumentation_never_started
touch "$STUB_DIR/dev/FAKE0001/no_document"
printf 'INSTRUMENTATION_STATUS: Error=Unable to find instrumentation info\nINSTRUMENTATION_STATUS_CODE: -1\n' | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_contains "a launch error" "$OUTPUT" "testRunFailed: Test run failed to complete. Unable to find instrumentation info"

bundled_case serial_low_battery
touch "$STUB_DIR/dev/FAKE0001/no_document"
{ started 1 homeScroll; status 1 homeScroll
  printf 'INSTRUMENTATION_STATUS: android.studio.display.benchmark=benchmark: old\nINSTRUMENTATION_STATUS: android.studio.v2display.benchmark=benchmark: ERRORS (not suppressed): LOW-BATTERY\nbenchmark: Charge it\n'
  printf 'INSTRUMENTATION_STATUS: stack=java.lang.AssertionError: other\nINSTRUMENTATION_STATUS_CODE: -2\nINSTRUMENTATION_CODE: -1\n'; } | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_eq "low battery exit" 1 "$RC"
assert_contains "low battery: the benchmark's own reason first" "$OUTPUT" "no ui result — ERRORS (not suppressed): LOW-BATTERY"
assert_contains "low battery: the advice" "$OUTPUT" "charge and unlock the device(s) and re-run"
assert_eq "the message file AGP would write" "ERRORS (not suppressed): LOW-BATTERY
Charge it" "$(cat "$(phone_dir FAKE0001)/additional-output/additionaltestoutput.benchmark.message_com.example.B.homeScroll.txt")"

bundled_case serial_install_failure
echo "adb: failed to install: Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" >"$STUB_DIR/dev/FAKE0001/install_error"
run_wrapper --serial FAKE0001
assert_eq "install failure exit" 1 "$RC"
assert_contains "install failure reason" "$OUTPUT" "could not install app-arm64-v8a.apk: adb: failed to install: Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]"
assert_not_contains "nothing is launched" "$(cat "$STUB_DIR/adb.log")" "am instrument"

bundled_case serial_output_folder_not_ready
echo "rm: /sdcard/x: Permission denied" >"$STUB_DIR/dev/FAKE0001/rm_error"
run_wrapper --serial FAKE0001
assert_eq "old output that stays exit" 1 "$RC"
assert_contains "old output that stays: the reason" "$OUTPUT" \
  "$BASE_LABEL: no ui result — could not remove the old output on the phone: rm: /sdcard/x: Permission denied"
assert_not_contains "nothing is launched on old output" "$(cat "$STUB_DIR/adb.log")" "am instrument"
rm "$STUB_DIR/dev/FAKE0001/rm_error"
: >"$STUB_DIR/dev/FAKE0001/mkdir_error"
run_wrapper --serial FAKE0001
assert_eq "no output folder exit" 1 "$RC"
# mkdir said nothing here: the reason must not borrow what an earlier command printed.
assert_eq "no output folder: the reason" "flag: $BASE_LABEL: no ui result — could not make the output folder on the phone: adb gave no reason" \
  "$(printf '%s\n' "$OUTPUT" | grep '^flag:')"
assert_not_contains "nothing is launched without the folder" "$(cat "$STUB_DIR/adb.log")" "am instrument"

bundled_case serial_unreadable_document
for content in '' '{}' '{"machine":{"mod' 'null'; do
  printf '%s' "$content" >"$STUB_DIR/dev/FAKE0001/document"
  run_wrapper --serial FAKE0001
  assert_eq "document '$content' exit" 1 "$RC"
  assert_contains "document '$content': the reason" "$OUTPUT" "no ui result — the tests' result document is empty or not valid JSON"
  assert_no_file "document '$content' is not kept as a result" "$(phone_dir FAKE0001)/results-ui.json"
done

bundled_case serial_failed_pull
echo "adb: error: connection reset" >"$STUB_DIR/dev/FAKE0001/pull_error"
run_wrapper --serial FAKE0001
assert_eq "a failed pull that brought a whole document exit" 0 "$RC"
assert_contains "…with a warning" "$OUTPUT" "keeping the result: could not pull the tests' output from the phone: adb: error: connection reset"
printf '{"half' >"$STUB_DIR/dev/FAKE0001/document"
run_wrapper --serial FAKE0001
assert_eq "a pull cut short exit" 1 "$RC"
assert_contains "a pull cut short: both reasons" "$OUTPUT" \
  "not valid JSON — could not pull the tests' output from the phone: adb: error: connection reset"
touch "$STUB_DIR/dev/FAKE0001/no_document"
rm "$STUB_DIR/dev/FAKE0001/document"
{ started 1 homeScroll; status 1 homeScroll
  printf 'INSTRUMENTATION_STATUS: stack=java.lang.Error: late\nINSTRUMENTATION_STATUS_CODE: -2\nINSTRUMENTATION_CODE: -1\n'; } | instrumentation FAKE0001
run_wrapper --serial FAKE0001
assert_contains "a failed test, then a failed pull: both reasons" "$OUTPUT" \
  "no ui result — homeScroll: java.lang.Error: late — could not pull the tests' output from the phone: adb: error: connection reset"

bundled_case serial_clears_the_last_run
run_wrapper --serial FAKE0001
echo "adb: failed" >"$STUB_DIR/dev/FAKE0001/install_error"
run_wrapper --serial FAKE0001
assert_no_file "no result from the run before" "$(phone_dir FAKE0001)/results-ui.json"
assert_no_file "no instrumentation output from the run before" "$(phone_dir FAKE0001)/instrumentation.txt"

# -- the hook -------------------------------------------------------------------
hook_case serial_hook
two_phones
run_wrapper --prepare
rm -f "$STUB_DIR/gradle.log"
run_wrapper --serial FAKE0002
assert_eq "serial hook exit" 0 "$RC"
assert_eq "the hook runs for this phone only, after the wake" \
  "args=[FAKE0002|ui|$FAKE2_LABEL|$(phone_dir FAKE0002)] env=[FAKE0002|ui|$FAKE2_LABEL|$(phone_dir FAKE0002)|FAKE0002] stdin=0 woken=1 gradle_started=no" \
  "$(cat "$STUB_DIR/hook.log")"
STUB_HOOK_SKIP="FAKE0002" ; export STUB_HOOK_SKIP
run_wrapper --serial FAKE0002
assert_eq "serial hook skip" 3 "$RC"
unset STUB_HOOK_SKIP
STUB_HOOK_FAIL="FAKE0002"; export STUB_HOOK_FAIL
: >"$STUB_DIR/adb.log"
run_wrapper --serial FAKE0002
assert_eq "serial hook failure" 1 "$RC"
assert_contains "serial hook failure named" "$OUTPUT" "$FAKE2_LABEL: pre-run hook failed (exit 1)"
assert_not_contains "nothing is measured after it" "$(cat "$STUB_DIR/adb.log")" "am instrument"
unset STUB_HOOK_FAIL

# -- two phones overlapping, from one bundle --------------------------------------
bundled_case serial_two_phones_overlap
echo 3 >"$STUB_DIR/dev/FAKE0001/delay"
echo 3 >"$STUB_DIR/dev/FAKE0002/delay"
start_wrapper() { # <log> <args…>: runs the wrapper in the background; its PID is $!
  local log="$1"
  shift
  (cd "$CASE_DIR" && PATH="$CASE_DIR/bin:$PATH" exec /bin/bash "$ROOT/scripts/benchmark/device-ui.sh" "$@") >"$log" 2>&1 </dev/null &
}
start_wrapper "$CASE_DIR/1.log" --serial FAKE0001; first=$!
start_wrapper "$CASE_DIR/2.log" --serial FAKE0002; second=$!
wait "$first"; assert_eq "first of two exit" 0 $?
wait "$second"; assert_eq "second of two exit" 0 $?
assert_eq "both were under way at once" "instrument instrument pull pull" \
  "$(grep -oE 'am instrument|FAKE000[12] pull' "$STUB_DIR/adb.log" | sed 's/.* //' | tr '\n' ' ' | sed 's/ $//')"
for s in FAKE0001 FAKE0002; do
  assert_contains "$s has its own result" "$(cat "$(phone_dir $s)/results-ui.json")" "\"from\":\"$s\""
  assert_contains "$s has its own log" "$(cat "$(phone_dir $s)/logcat.txt")" "log of $s"
done
assert_contains "the first names its phone" "$(cat "$CASE_DIR/1.log")" "$BASE_LABEL"
assert_not_contains "the first says nothing of the other" "$(cat "$CASE_DIR/1.log")" "$FAKE2_LABEL"

# -- an interrupted run ends the test on the phone ----------------------------------
PHONE_CLEANUP="shell am force-stop com.example.app.macro
shell am force-stop com.example.app
shell pkill -f '[/]media/com.example.app.macro/temporaryScript'
shell pkill -HUP -f '[t]race_output.pb'
shell pkill -f '[t]race_processor_shell -D'
uninstall com.example.app
uninstall com.example.app.macro"
# left_behind: the run's processes that still exist, as `<what it was>;`. A killed one may take a moment to go.
left_behind() {
  local pid call left tries=0
  while :; do
    left="$(pgrep -f "$CASE_DIR/" | sed 's/$/ under the app root;/')"
    while read -r pid call; do
      if kill -0 "$pid" 2>/dev/null; then left="$left$call;"; fi
    done <"$STUB_DIR/pids"
    [ -n "$left" ] && [ "$tries" -lt 10 ] || break
    sleep 0.1
    tries=$((tries + 1))
  done
  printf '%s' "$left"
}
# interrupt_at <signal> <regex> [second signal]: runs FAKE0001, sends the signal once an adb call matches, a second
# one after a second when given, and waits. Sets RC,
# TOOK (whole seconds), CLEANUP (the adb calls after the signal) and LEFT (see left_behind).
interrupt_at() {
  local tries=0 pid call run watchdog
  : >"$STUB_DIR/adb.log"
  : >"$STUB_DIR/pids"
  # Job control: without it a shell starts its background commands with SIGINT ignored.
  set -m
  start_wrapper "$CASE_DIR/1.log" --serial FAKE0001; run=$!
  set +m
  until grep -qE "$2" "$STUB_DIR/adb.log" || [ "$tries" -ge 100 ]; do sleep 0.1; tries=$((tries + 1)); done
  [ "$tries" -lt 100 ] || bad "$CASE: no adb call matched '$2'"
  sleep 0.3
  : >"$STUB_DIR/adb.log"
  TOOK=$SECONDS
  kill -s "$1" "$run"
  [ -z "${3:-}" ] || (sleep 1; kill -s "$3" "$run") &
  # A script that never ends would hang these tests too.
  (sleep 15; while read -r pid call; do kill -KILL "$pid"; done <"$STUB_DIR/pids"; kill -KILL "$run") >/dev/null 2>&1 &
  watchdog=$!
  wait "$run" 2>/dev/null
  RC=$?
  kill "$watchdog" $(pgrep -P "$watchdog") 2>/dev/null
  wait "$watchdog" 2>/dev/null
  TOOK=$((SECONDS - TOOK))
  CLEANUP="$(sed 's/^adb -s FAKE0001 //' "$STUB_DIR/adb.log")"
  LEFT="$(left_behind)"
  while read -r pid call; do kill -KILL "$pid" 2>/dev/null; done <"$STUB_DIR/pids"
}

# hang_after_launch <regex>: matching calls hang from the launch of the tests on; the run makes some of the
# same ones before it.
hang_after_launch() {
  rm -f "$STUB_DIR/dev/FAKE0001/hang"
  : >"$STUB_DIR/adb.log"
  (until grep -q 'am instrument' "$STUB_DIR/adb.log"; do sleep 0.1; done; echo "$1" >"$STUB_DIR/dev/FAKE0001/hang") &
}

bundled_case serial_interrupted
echo forever >"$STUB_DIR/dev/FAKE0001/delay"
interrupt_at TERM 'am instrument'
assert_eq "an interrupted run dies of the signal" 143 "$RC"
assert_eq "it ends the tests, their tracing included, and removes both apps" "$PHONE_CLEANUP" "$CLEANUP"
assert_eq "none of its processes is left" "" "$LEFT"

# The test's own adb call doesn't end just because the app was stopped.
bundled_case serial_interrupted_with_a_stuck_test
echo stuck >"$STUB_DIR/dev/FAKE0001/delay"
for signal in TERM INT HUP; do
  interrupt_at "$signal" 'am instrument'
  assert_eq "stuck test, SIG$signal: dies of the signal" "$((128 + $(kill -l "$signal")))" "$RC"
  assert_eq "stuck test, SIG$signal: cleans the phone" "$PHONE_CLEANUP" "$CLEANUP"
  assert_eq "stuck test, SIG$signal: nothing is left" "" "$LEFT"
done

bundled_case serial_interrupted_during_an_install
echo '^install .*test.apk' >"$STUB_DIR/dev/FAKE0001/hang"
interrupt_at TERM 'install .*test.apk'
assert_eq "during an install: dies of the signal" 143 "$RC"
assert_eq "during an install: cleans the phone" "$PHONE_CLEANUP" "$CLEANUP"
assert_eq "during an install: nothing is left" "" "$LEFT"

hook_case serial_interrupted_during_the_hook
one_phone
run_wrapper --prepare
echo 'echo staged' >"$STUB_DIR/dev/FAKE0001/hang"
interrupt_at TERM 'echo staged'
assert_eq "during the hook: dies of the signal" 143 "$RC"
assert_eq "during the hook: cleans the phone" "$PHONE_CLEANUP" "$CLEANUP"
assert_eq "during the hook: neither it nor its adb call is left" "" "$LEFT"

# A hook that tidies up on SIGTERM may start another adb call, and may be gone before that call is. The call is slow,
# so it takes longer than the script's own cleanup, and then hangs, so the script has to end it.
echo 'echo tidy' >"$STUB_DIR/dev/FAKE0001/slow"
for tidy in 'adb -s "$1" shell echo tidy; exit 1' 'adb -s "$1" shell echo tidy & exit 1'; do
  printf '#!/usr/bin/env bash\ntrap '"'%s'"' TERM\nadb -s "$1" shell echo staged\nsleep 60\n' "$tidy" >"$CASE_DIR/$HOOK_NAME"
  echo 'echo (staged|tidy)' >"$STUB_DIR/dev/FAKE0001/hang"
  interrupt_at TERM 'echo staged'
  assert_eq "a hook that traps SIGTERM ($tidy): dies of the signal" 143 "$RC"
  assert_contains "a hook that traps SIGTERM ($tidy): tidies up" "$CLEANUP" "shell echo tidy"
  assert_eq "a hook that traps SIGTERM ($tidy): nothing is left" "" "$LEFT"
  if [ "$TOOK" -lt 10 ]; then ok; else bad "a hook that traps SIGTERM ($tidy): took $TOOK s"; fi
  # A hook that gets done is not waited for any longer.
  echo 'echo staged' >"$STUB_DIR/dev/FAKE0001/hang"
  interrupt_at TERM 'echo staged'
  assert_contains "a hook that is soon done ($tidy): tidies up" "$CLEANUP" "shell echo tidy"
  if [ "$TOOK" -lt "$SAGE_DEVICE_TEST_INTERRUPT_LIMIT" ]; then ok; else bad "a hook that is soon done ($tidy): took $TOOK s"; fi
done

# The shell around the hook leads its process group and dies of the SIGTERM. If something in the group is still stopped
# at that point, the kernel sends the whole group SIGHUP, which ends the hook before it has tidied up. The function
# leaves time for that between one process and the next.
hook_case serial_interrupted_hook_continued_slowly
one_phone
WRAPPER_EXTRA="$WRAPPER_EXTRA"'
kill() {
  local pid
  if [ "$1" != -CONT ]; then builtin kill "$@"; return; fi
  shift
  for pid; do builtin kill -CONT "$pid"; sleep 0.2; done
}'
write_wrapper
run_wrapper --prepare
printf '#!/usr/bin/env bash\ntrap '"'%s'"' TERM\nadb -s "$1" shell echo staged\nsleep 60\n' \
  'adb -s "$1" shell echo tidy; exit 1' >"$CASE_DIR/$HOOK_NAME"
echo 'echo staged' >"$STUB_DIR/dev/FAKE0001/hang"
interrupt_at TERM 'echo staged'
assert_eq "a hook continued slowly: dies of the signal" 143 "$RC"
assert_contains "a hook continued slowly: tidies up" "$CLEANUP" "shell echo tidy"
assert_eq "a hook continued slowly: nothing is left" "" "$LEFT"

# A signal that arrives while bash forks can be pending in the copy too, which then runs the trap itself. The window is
# too short to hit on purpose, so a hook function, which runs in such a copy, calls the trap's command.
bundled_case serial_interrupted_in_a_copy_of_the_shell
WRAPPER_EXTRA='in_a_copy() { interrupt_serial TERM; }
PRE_RUN_HOOK=in_a_copy'
write_wrapper
run_wrapper --serial FAKE0001
assert_eq "a signal in a copy of the shell: the script itself goes on" 1 "$RC"
assert_contains "a signal in a copy of the shell: ends the copy" "$OUTPUT" "pre-run hook failed (exit 143)"
assert_not_contains "a signal in a copy of the shell: is left to the script" "$OUTPUT" "==> Interrupted"
assert_eq "a signal in a copy of the shell: no cleanup but the one before the hook" 2 "$(grep -c uninstall "$STUB_DIR/adb.log")"

# The trap can run during the `IFS= read` that names the started tests, and then has that empty IFS. The function
# sends the signal at just that point.
bundled_case serial_interrupted_while_reading_the_started_tests
echo stuck >"$STUB_DIR/dev/FAKE0001/delay"
WRAPPER_EXTRA='read() {
  builtin read "$@"
  local rc=$?
  [ "${FUNCNAME[1]}" != run_tests_on_phone ] || kill -TERM $$
  return "$rc"
}'
write_wrapper
: >"$STUB_DIR/pids"
run_wrapper --serial FAKE0001
assert_eq "a signal with an empty IFS: dies of the signal" 143 "$RC"
assert_eq "a signal with an empty IFS: nothing is left" "" "$(left_behind)"
while read -r pid _; do kill -KILL "$pid" 2>/dev/null; done <"$STUB_DIR/pids"

# A signal in the command substitution after a `wait` makes the cleanup's first `wait` return early. The function
# sends the signal at just that point, and the slow first command shows whether the next one waits for it.
bundled_case serial_interrupted_just_after_a_wait
echo stuck >"$STUB_DIR/dev/FAKE0001/delay"
WRAPPER_EXTRA='awk() {
  if [ "${FUNCNAME[1]}" = run_tests_on_phone ] && [ ! -e "$STUB_DIR/dev/FAKE0001/slow" ]; then
    : >"$STUB_DIR/adb.log"
    echo "force-stop com.example.app.macro" >"$STUB_DIR/dev/FAKE0001/slow"
    kill -s "$TEST_SIGNAL" $$
  fi
  command awk "$@"
}'
write_wrapper
for signal in TERM INT HUP; do
  rm -f "$STUB_DIR/dev/FAKE0001/slow"
  : >"$STUB_DIR/pids"
  # Job control, as in interrupt_at, so that the script can trap SIGINT.
  set -m
  TEST_SIGNAL="$signal" start_wrapper "$CASE_DIR/1.log" --serial FAKE0001
  set +m
  wait $! 2>/dev/null
  RC=$?
  assert_eq "just after a wait, SIG$signal: dies of the signal" "$((128 + $(kill -l "$signal")))" "$RC"
  assert_eq "just after a wait, SIG$signal: cleans the phone in order" "$PHONE_CLEANUP" \
    "$(sed 's/^adb -s FAKE0001 //' "$STUB_DIR/adb.log")"
  assert_eq "just after a wait, SIG$signal: nothing is left" "" "$(left_behind)"
  while read -r pid _; do kill -KILL "$pid" 2>/dev/null; done <"$STUB_DIR/pids"
done

# A question to the phone that gets no answer must not hold the signal up.
for question in 'get-state' 'KEYCODE_WAKEUP' 'getprop ro.product.model' 'echo recording' 'getprop ro.product.cpu.abilist' 'shell date'; do
  bundled_case "serial_interrupted_at_$(printf '%s' "$question" | tr -c 'A-Za-z0-9\n' '_')"
  echo "$question" >"$STUB_DIR/dev/FAKE0001/hang"
  interrupt_at TERM "$question"
  assert_eq "stalled at '$question': dies of the signal" 143 "$RC"
  assert_eq "stalled at '$question': cleans the phone" "$PHONE_CLEANUP" "$CLEANUP"
  assert_eq "stalled at '$question': nothing is left" "" "$LEFT"
  assert_contains "stalled at '$question': says it was interrupted" "$(cat "$CASE_DIR/1.log")" "==> Interrupted (SIGTERM)"
done

# The caller kills the script 10 seconds after its signal, so an adb that never answers must not hold it longer.
bundled_case serial_interrupted_with_a_stalled_adb
echo stuck >"$STUB_DIR/dev/FAKE0001/delay"
for stalled in 'force-stop com.example.app$' 'uninstall'; do
  hang_after_launch "$stalled"
  # A second signal, as from an impatient caller, must not cut the cleanup short or change how the run ends.
  interrupt_at TERM 'am instrument' INT
  assert_eq "adb stalled at $stalled: dies of the signal" 143 "$RC"
  if [ "$TOOK" -lt 10 ]; then ok; else bad "adb stalled at $stalled: took $TOOK s"; fi
  assert_eq "adb stalled at $stalled: nothing is left" "" "$LEFT"
  assert_eq "adb stalled at $stalled: is interrupted once" 1 "$(grep -c '==> Interrupted' "$CASE_DIR/1.log")"
  assert_contains "adb stalled at $stalled: says so" "$(cat "$CASE_DIR/1.log")" "did not answer in time"
done

# A finished measurement is not lost to a phone that stalls while it is cleaned up.
bundled_case serial_stalled_after_the_tests
echo 1 >"$STUB_DIR/dev/FAKE0001/delay"
: >"$STUB_DIR/pids"
hang_after_launch '^uninstall'
run_wrapper --serial FAKE0001
assert_eq "stalled closing cleanup exit" 0 "$RC"
assert_file "stalled closing cleanup: the result is kept" "$(phone_dir FAKE0001)/results-ui.json"
assert_eq "stalled closing cleanup: a warning, then the result, and nothing else" \
"warning: $BASE_LABEL did not answer in time: its next --serial run removes what is left on it
    $BASE_LABEL   measured
✔ measured the ui axis on 1 device(s) — artifacts in <CASE>/app/build/perfbench-device/ui/devices/FAKE0001/" \
  "$(printf '%s\n' "$OUTPUT" | sed '1,/started homeScroll/d')"
assert_eq "stalled closing cleanup: nothing is left" "" "$(left_behind)"

bundled_case serial_interrupted_during_the_closing_cleanup
echo 36 >"$STUB_DIR/dev/FAKE0001/sdk"
echo 'clear-debug-app' >"$STUB_DIR/dev/FAKE0001/hang"
interrupt_at TERM 'clear-debug-app'
assert_eq "during a stalled closing cleanup: dies of the signal" 143 "$RC"
if [ "$TOOK" -lt 10 ]; then ok; else bad "during a stalled closing cleanup: took $TOOK s"; fi
assert_eq "during a stalled closing cleanup: nothing is left" "" "$LEFT"

new_case help_names_the_per_device_modes
run_wrapper -h
assert_contains "help --prepare" "$OUTPUT" "--prepare"
assert_contains "help --serial" "$OUTPUT" "--serial <serial>"

echo "device-script tests: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
