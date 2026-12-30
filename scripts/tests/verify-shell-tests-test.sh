#!/usr/bin/env bash
#
# verify-shell-tests-test.sh — tests for the shell-test task of SAGE's own scripts/verify.sh, without a build.
#
# Copies verify.sh and verify-lib.sh into a throwaway root with test scripts written here and a stub
# ./gradlew, and runs `scripts/verify.sh shell-test` there under /bin/bash (macOS's is 3.2). Covers which
# scripts run and how often, the pass count each must report, how a failure is named in summary.txt, and
# that an interrupted run leaves no process and no folder behind.
#
# Usage: /bin/bash scripts/tests/verify-shell-tests-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"
trap 'rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }

DEVICE_TEST="testing/perfbench/scripts/test/device-script-test.sh"

# new_case <name>: a root whose device script test passes through Gradle, with no other test.
new_case() {
  ROOT="$TMP/$1/root"
  export RAN="$TMP/$1/ran" TMPDIR="$TMP/$1/tmp"
  mkdir -p "$ROOT/scripts/tests" "$ROOT/${DEVICE_TEST%/*}" "$TMPDIR"
  : >"$RAN"
  cp "$SCRIPTS/verify.sh" "$SCRIPTS/verify-lib.sh" "$ROOT/scripts/"
  printf 'echo "device script test" >>"$RAN"\n' >"$ROOT/$DEVICE_TEST"
  gradlew 'echo "device-script tests: 7 passed, 0 failed"'
}
# gradlew <commands>: what the stub does after noting its arguments.
gradlew() {
  printf '#!/bin/bash\necho "gradlew $*" >>"$RAN"\n%s\n' "$1" >"$ROOT/gradlew"
  chmod +x "$ROOT/gradlew"
}
# script <name> <commands>: a test script that notes its run first.
script() { printf 'echo "%s" >>"$RAN"\n%s\n' "$1" "$2" >"$ROOT/scripts/tests/$1-test.sh"; }
run_shell_tests() {
  (cd "$ROOT" && /bin/bash scripts/verify.sh shell-test) >"$TMP/out" 2>&1 </dev/null
  RC=$?
  SUMMARY="$(cat "$ROOT/build/verification/summary.txt")"
  LOG="$(cat "$ROOT/build/verification/logs/shell-test.log")"
}

# ---- every script runs once and must report a pass count ------------------
new_case passes
for name in a b c d e f; do script "$name" "echo '$name: 3 passed, 0 failed'"; done
run_shell_tests
assert_eq "all pass: exit" 0 "$RC"
assert_eq "all pass: each script once, the device script test only through Gradle" \
  "a b c d e f gradlew deviceScriptTest --rerun --build-cache --console=plain " "$(LC_ALL=C sort "$RAN" | tr '\n' ' ')"
assert_contains "all pass: the log has a script's count" "$LOG" "  a: 3 passed, 0 failed"
assert_contains "all pass: the log has the device script test's count" "$LOG" "  device-script tests: 7 passed, 0 failed"
assert_contains "all pass: the number of scripts" "$LOG" "shell tests run: 7"
assert_not_contains "all pass: names no failure" "$LOG" "failed shell tests"
assert_eq "all pass: no temp folder is left" "" "$(ls "$TMPDIR")"

new_case no_count_from_gradle
script a "echo 'a: 3 passed, 0 failed'"
gradlew 'echo "> Task :testing:perfbench:deviceScriptTest UP-TO-DATE"; echo "BUILD SUCCESSFUL in 1s"'
run_shell_tests
assert_eq "Gradle reports no count: exit" 1 "$RC"
assert_contains "Gradle reports no count: named" "$SUMMARY" "$DEVICE_TEST (1 of 1): did not report any passing check"

new_case no_count_from_a_script
script a "echo 'a: 0 passed, 0 failed'"
run_shell_tests
assert_eq "a count of zero: exit" 1 "$RC"
assert_contains "a count of zero: named" "$SUMMARY" "scripts/tests/a-test.sh (1 of 1): did not report any passing check"

new_case none
run_shell_tests
assert_eq "no test script: exit" 1 "$RC"
assert_contains "no test script: says so" "$SUMMARY" "error: no shell test found"

# ---- the summary names each failed script and its checks ------------------
new_case failures
script a "echo 'FAIL: the first check: expected 1 in:' >&2; echo 'more about it'; echo 'FAIL: the second check'; echo 'a: 1 passed, 2 failed'; exit 1"
script b "echo \"FAIL: ends with 'OVERALL: PASS'\"; exit 1"
script c "echo 'c: line 3: oops'; exit 9"
for name in d e f; do script "$name" "echo '$name: 3 passed, 0 failed'"; done
run_shell_tests
assert_eq "failures: exit" 1 "$RC"
assert_contains "failures: the first check" "$SUMMARY" "scripts/tests/a-test.sh (1 of 2): the first check: expected 1 in:"
assert_contains "failures: the second check" "$SUMMARY" "scripts/tests/a-test.sh (2 of 2): the second check"
assert_contains "failures: a check that mentions the verdict line" "$SUMMARY" "scripts/tests/b-test.sh (1 of 1): ends with 'OVERALL PASS'"
assert_contains "failures: a script that names no check" "$SUMMARY" "scripts/tests/c-test.sh (1 of 1): exit status 9 without a failing check"
assert_not_contains "failures: a script that passed" "$SUMMARY" "scripts/tests/d-test.sh"
assert_contains "failures: the whole output is in the log" "$LOG" "  more about it"
assert_eq "failures: the others still ran" 7 "$(grep -c . "$RAN")"

new_case failure_through_gradle
script a "echo 'a: 3 passed, 0 failed'"
gradlew 'echo "FAIL: stuck test: cleans the phone"; echo "* What went wrong:"; echo "Execution failed for task"; echo "* Try:"; exit 1'
run_shell_tests
assert_eq "failure through Gradle: exit" 1 "$RC"
assert_contains "failure through Gradle: names the script and the check" "$SUMMARY" "$DEVICE_TEST (1 of 1): stuck test: cleans the phone"

new_case many_failures
for name in a b c; do script "$name" 'for i in 1 2 3 4 5 6 7 8 9; do echo "FAIL: check $i"; done; exit 1'; done
run_shell_tests
for name in a b c; do
  assert_contains "many failures: $name is named" "$SUMMARY" "scripts/tests/$name-test.sh (3 of 9): check 3"
done

# ---- an interrupted run leaves nothing behind -----------------------------
# As many scripts run side by side as there are processors; this case has three.
SLOTS="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 1)"
[ "$SLOTS" -le 3 ] || SLOTS=3
# interrupted <signal> <script|group>: signals the script alone or its process group once its test scripts run.
interrupted() {
  local tries=0 run left pid
  new_case "interrupted_$1_$2"
  # Each has a temp folder of its own and a child that would outlive it.
  for name in a b; do
    script "$name" 'mine="$(mktemp -d "$TMPDIR/mine.XXXXXX")"; trap '"'rm -rf \"\$mine\"'"' EXIT
sleep 300 & echo "$$ $!" >>"$RAN.pids"; sleep 300; echo "went on" >>"$RAN"'
  done
  gradlew 'echo "$$" >>"$RAN.pids"; exec sleep 300'
  : >"$RAN.pids"
  # Job control gives the run a process group of its own and leaves SIGINT alone.
  set -m
  (cd "$ROOT" && exec /bin/bash scripts/verify.sh shell-test) >"$TMP/out" 2>&1 </dev/null &
  run=$!
  set +m
  until [ "$(grep -c . "$RAN.pids")" -eq "$SLOTS" ] || [ "$tries" -ge 200 ]; do sleep 0.05; tries=$((tries + 1)); done
  assert_eq "$1 to the $2: the scripts had started" "$SLOTS" "$(grep -c . "$RAN.pids")"
  if [ "$2" = group ]; then kill -s "$1" -- "-$run"; else kill -s "$1" "$run"; fi
  wait "$run" 2>/dev/null
  RC=$?
  assert_eq "$1 to the $2: exit" "$((128 + $(kill -l "$1")))" "$RC"
  tries=0
  while :; do
    left="$(ls "$TMPDIR")"
    for pid in $(cat "$RAN.pids"); do ! kill -0 "$pid" 2>/dev/null || left="$left process $pid"; done
    [ -n "$left" ] && [ "$tries" -lt 100 ] || break
    sleep 0.1
    tries=$((tries + 1))
  done
  assert_eq "$1 to the $2: no process and no temp folder is left" "" "$left"
  assert_not_contains "$1 to the $2: no script went on" "$(cat "$RAN")" "went on"
  # shellcheck disable=SC2046
  kill -KILL $(cat "$RAN.pids") 2>/dev/null
}
interrupted TERM script
interrupted TERM group
interrupted INT group
interrupted HUP group

# If a test script dies of the SIGTERM while something it started is still stopped, the kernel sends its process group
# SIGHUP, which ends what it started before that has tidied up. The function leaves time for that between one process
# and the next.
new_case interrupted_and_continued_slowly
script a '/bin/bash -c '"'"'trap "echo tidied up >>\"\$RAN\"; exit 1" TERM; echo $$ >>"$RAN.pids"; sleep 300; exit 1'"'"'; exit 1'
gradlew 'exit 0'
: >"$RAN.pids"
kill() {
  local pid
  if [ "$1" != -CONT ]; then builtin kill "$@"; return; fi
  shift
  for pid; do builtin kill -CONT "$pid"; sleep 0.2; done
}
export -f kill
set -m
(cd "$ROOT" && exec /bin/bash scripts/verify.sh shell-test) >"$TMP/out" 2>&1 </dev/null &
run=$!
set +m
unset -f kill
tries=0
until [ -s "$RAN.pids" ] || [ "$tries" -ge 200 ]; do sleep 0.05; tries=$((tries + 1)); done
sleep 0.3
kill -s TERM "$run"
wait "$run" 2>/dev/null
assert_eq "continued slowly: exit" 143 $?
# verify.sh itself ends at once; the shell its tasks run in stops the tests after that.
tries=0
while kill -0 "$(cat "$RAN.pids")" 2>/dev/null && [ "$tries" -lt 100 ]; do sleep 0.1; tries=$((tries + 1)); done
assert_contains "continued slowly: what a script started tidies up" "$(cat "$RAN")" "tidied up"

echo "verify-shell-tests-test: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
