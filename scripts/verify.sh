#!/usr/bin/env bash
#
# verify.sh — the gate: run every check CI runs on a pull request, summarise, and collect the artifacts.
#
# Usage:
#   scripts/verify.sh                       # run everything
#   scripts/verify.sh static-analysis       # run only the named task(s); see --list
#   scripts/verify.sh --rerun               # force every Gradle task to execute (no up-to-date, no cache)
#   scripts/verify.sh --list                # print the task names
#
# Tasks, in order: daemon-args (no tracked file overrides the daemon JVM args on the command line; in
# an app, also that its gradle.properties matches SAGE's), config (the configuration check),
# static-analysis (ktlint + detekt, every module, plus the Android API check of every sage.jvm module),
# unit-test (every module's JVM, Android host and plain JVM tests, with the screenshot modules' goldens
# compared; fails if a module with test sources ran none, or nothing ran at all),
# android-compile (every module's assemble, release included, and
# androidDeviceTest compile), build-logic (sage-build-logic's own checks), shell-test (every
# scripts/tests script test, and perfbench's through Gradle's deviceScriptTest). Modules are found by
# Gradle's task-name selectors, so a new module is covered without editing this file.
#
# JavaScript is not here: CI's `js` job (.github/workflows/ci.yml) compiles and tests it, and the same
# command runs locally: ./gradlew -Psage.js=true jsTest compileKotlinJs
#
# Output: build/verification/summary.txt (task table, OVERALL: PASS|FAIL), logs/ and collected reports.
# Exit status: 0 if every task passed, 1 if any failed, 2 on a usage error.
#
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=/dev/null
. "$ROOT/scripts/verify-lib.sh"

VERIFY_ROOT="$ROOT"
VERIFY_SUBMODULE=""
VERIFY_GRADLE_FLAGS=(--build-cache --console=plain)
VERIFY_TASKS=(
  "daemon-args|shell|scripts/check-daemon-args.sh"
  "config|gradle|help"
  "static-analysis|gradle|ktlintCheck detekt androidApiCheck --continue"
  "unit-test|fn|verify_unit_tests"
  "android-compile|gradle|assemble compileAndroidDeviceTest --continue"
  "build-logic|gradle|buildLogicCheck"
  "shell-test|fn|verify_shell_tests"
)

# Directories that hold test sources and the module that owns each: `<module>/src/<set>` where <set>
# is `test` or ends in `Test`, with at least one file in it. Prints module paths, one per line.
verify__modules_with_tests() {
  local d m
  find . -path ./.git -prune -o -type d \( -path '*/src/test' -o -path '*/src/*Test' \) -print 2>/dev/null \
    | while read -r d; do
        case "$d" in */build/*) continue ;; esac
        case "$d" in ./*/src/*/*) continue ;; esac               # a source set directory itself, not a nested one
        case "$d" in */src/androidTest | */src/androidDeviceTest | */src/androidInstrumentedTest) continue ;; esac   # run on a device
        if [ -n "$(find "$d" -type f -print -quit)" ]; then m="${d%/src/*}"; echo "${m#./}"; fi
      done | sort -u
}

# unit-test: run every kind of module test through the task-name selectors (jvmTest: KMP JVM target;
# test: plain JVM and Android unit tests; testAndroid: KMP Android host tests), then insist that tests
# really ran. verifyPaparazziDebug makes the screenshot modules' `test` compare with the goldens; alone it only renders.
# A Gradle invocation that matches nothing succeeds, so success alone proves nothing.
verify_unit_tests() {
  # Stale results would mask a task that no longer runs; clearing them also makes Gradle execute the
  # tests again (from the build cache if the inputs are unchanged).
  find . -path ./.git -prune -o -type d -path '*/build/test-results' -prune -exec rm -rf -- {} + 2>/dev/null
  "$VERIFY_GRADLE" test verifyPaparazziDebug jvmTest testAndroid --continue "${VERIFY_GRADLE_FLAGS[@]}" || return 1

  local xml total=0 skipped=0 failures=0 files=0 line n s f
  while IFS= read -r xml; do
    line="$(grep -m1 -o '<testsuite [^>]*' "$xml")"
    n="$(printf '%s' "$line" | sed -n 's/.* tests="\([0-9]*\)".*/\1/p')"
    s="$(printf '%s' "$line" | sed -n 's/.* skipped="\([0-9]*\)".*/\1/p')"
    f="$(printf '%s' "$line" | sed -n 's/.* failures="\([0-9]*\)".*/\1/p')"
    total=$((total + ${n:-0})); skipped=$((skipped + ${s:-0})); failures=$((failures + ${f:-0})); files=$((files + 1))
  done < <(find . -path ./.git -prune -o -path '*/build/test-results/*' -name 'TEST-*.xml' -print)
  echo "unit tests: $total run in $files classes ($skipped skipped, $failures failed)"
  if [ $((total - skipped)) -le 0 ]; then
    echo "error: no unit test was executed" >&2
    return 1
  fi

  local m missing=0
  while IFS= read -r m; do
    case "$m" in sage-build-logic/*) continue ;; esac   # an included build: the build-logic task runs its tests
    if ! find "$m/build/test-results" -name 'TEST-*.xml' -print -quit 2>/dev/null | grep -q .; then
      echo "error: module $m has test sources but produced no test results" >&2
      missing=1
    fi
  done < <(verify__modules_with_tests)
  [ "$missing" -eq 0 ]
}

# shell-test: every script test in the repo (scripts/tests/*.sh, and scripts/test/*.sh under any module), each of
# which must report a non-zero pass count. perfbench's is run by the Gradle task that wires it into `check`, so that
# the wiring is tested too; --rerun, because an up-to-date task runs nothing and reports no count.
# The tests are independent: a few run side by side. Their output is indented, so that the list of failures at the
# end is what the summary's excerpt shows, and not a line of Gradle's that the excerpt prefers.
verify_shell_tests() {
  local gradle_test="./testing/perfbench/scripts/test/device-script-test.sh"
  local t n=1 i=0 j jobs running passed total per failed=0 rc=0
  local -a tests command statuses slot_test
  tests=("$gradle_test")
  while IFS= read -r t; do
    [ "$t" != "$gradle_test" ] || continue
    tests[$n]="$t"; n=$((n + 1))
  done < <(find . -path ./.git -prune -o \( -path '*/scripts/tests/*-test.sh' -o -path '*/scripts/test/*-test.sh' -o -path './scripts/app-test/*-test.sh' \) -type f -print | grep -v '/build/' | sort)
  if [ "$n" -eq 1 ]; then echo "error: no shell test found" >&2; return 1; fi
  jobs="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 1)"
  case "$jobs" in '' | *[!0-9]*) jobs=1 ;; esac
  [ "$jobs" -ge 1 ] || jobs=1
  [ "$jobs" -le 4 ] || jobs=4

  VERIFY__SHELL_TEST_PIDS=()
  VERIFY__SHELL_TEST_TMP=""
  VERIFY__SHELL_TEST_SHELL="$(verify__this_shell)"
  trap 'verify__stop_shell_tests HUP' HUP
  trap 'verify__stop_shell_tests INT' INT
  trap 'verify__stop_shell_tests TERM' TERM
  VERIFY__SHELL_TEST_TMP="$(mktemp -d "${TMPDIR:-/tmp}/verify-shell-tests.XXXXXX")" \
    || { echo "error: cannot make a temp directory" >&2; return 1; }

  while :; do
    running=0
    for ((j = 0; j < jobs; j++)); do
      if [ -n "${VERIFY__SHELL_TEST_PIDS[$j]:-}" ]; then
        if kill -0 "${VERIFY__SHELL_TEST_PIDS[$j]}" 2>/dev/null; then running=1; continue; fi
        wait "${VERIFY__SHELL_TEST_PIDS[$j]}" 2>/dev/null
        statuses[${slot_test[$j]}]=$?
        VERIFY__SHELL_TEST_PIDS[$j]=""
      fi
      [ "$i" -lt "$n" ] || continue
      if [ "$i" -eq 0 ]; then
        command=("$VERIFY_GRADLE" deviceScriptTest --rerun "${VERIFY_GRADLE_FLAGS[@]}")
      else
        command=(/bin/bash "${tests[$i]}")
      fi
      # Each test gets a process group of its own, so that an interrupted run can end all of it. The stop signals are
      # reset so that a test that checks signal handling runs the same whatever its caller ignored. TMPDIR is inside
      # this step's own folder, which goes at the end, for what a killed script can't remove itself.
      mkdir "$VERIFY__SHELL_TEST_TMP/$i"
      set -m
      TMPDIR="$VERIFY__SHELL_TEST_TMP/$i" perl -e '$SIG{$_} = "DEFAULT" for split " ", shift; exec @ARGV; die "exec: $!\n"' \
        "HUP INT QUIT PIPE ALRM TERM USR1 USR2" "${command[@]}" >"$VERIFY__SHELL_TEST_TMP/$i.out" 2>&1 </dev/null &
      VERIFY__SHELL_TEST_PIDS[$j]=$!
      set +m
      slot_test[$j]=$i
      i=$((i + 1)); running=1
    done
    [ "$running" -eq 1 ] || break
    # A signal sent to this script alone ends it at once, but not the subshell its tasks run in.
    kill -0 "$$" 2>/dev/null || verify__stop_shell_tests TERM
    sleep 0.05
  done

  for ((i = 0; i < n; i++)); do
    t="${tests[$i]#./}"
    echo "== $t"
    passed="$(sed -n 's/.*: \([0-9][0-9]*\) passed, 0 failed.*/\1/p' "$VERIFY__SHELL_TEST_TMP/$i.out" | tail -1)"
    if [ "${statuses[$i]}" -ne 0 ]; then
      sed 's/^/  /' "$VERIFY__SHELL_TEST_TMP/$i.out"
      sed -n 's/^FAIL: *//p' "$VERIFY__SHELL_TEST_TMP/$i.out" >"$VERIFY__SHELL_TEST_TMP/$i.failed"
      [ -s "$VERIFY__SHELL_TEST_TMP/$i.failed" ] \
        || echo "exit status ${statuses[$i]} without a failing check" >"$VERIFY__SHELL_TEST_TMP/$i.failed"
    elif [ "${passed:-0}" -le 0 ]; then
      sed 's/^/  /' "$VERIFY__SHELL_TEST_TMP/$i.out"
      echo "did not report any passing check" >"$VERIFY__SHELL_TEST_TMP/$i.failed"
    else
      grep ' passed, 0 failed' "$VERIFY__SHELL_TEST_TMP/$i.out" | sed 's/^/  /'
      continue
    fi
    failed=$((failed + 1))
  done
  echo "shell tests run: $n"
  if [ "$failed" -gt 0 ]; then
    rc=1
    # The excerpt is 10 lines, without any that says "OVERALL:".
    echo "failed shell tests: $failed"
    per=$((9 / failed)); [ "$per" -ge 1 ] || per=1
    for ((i = 0; i < n; i++)); do
      [ -f "$VERIFY__SHELL_TEST_TMP/$i.failed" ] || continue
      total="$(wc -l <"$VERIFY__SHELL_TEST_TMP/$i.failed" | tr -d ' ')"
      sed 's/OVERALL:/OVERALL/g' "$VERIFY__SHELL_TEST_TMP/$i.failed" \
        | awk -v t="${tests[$i]#./}" -v total="$total" -v per="$per" 'NR <= per { printf "%s (%d of %d): %s\n", t, NR, total, $0 }'
    done
  fi
  rm -rf "$VERIFY__SHELL_TEST_TMP"
  return "$rc"
}

# The process id of the shell this runs in, a subshell included: bash 3.2 has no BASHPID. Keep in step with
# interrupt_serial in testing/perfbench/scripts/device-common.sh.
verify__this_shell() { exec sh -c 'echo "$PPID"'; }

# Stops (SIGSTOP) each process given and everything under it, and prints their ids. A parent is stopped before its
# children are listed, so it can't start another one in between, but printed after them, for verify__terminate_stopped.
# Keep both in step with stop_tree and terminate_stopped in testing/perfbench/scripts/device-common.sh, which is also
# used on its own, so they can't share them.
verify__stop_tree() {
  local pid
  for pid; do
    kill -STOP "$pid" 2>/dev/null || continue
    # shellcheck disable=SC2046
    verify__stop_tree $(pgrep -P "$pid")
    echo "$pid"
  done
}

# Sends SIGTERM to each process given, in the order verify__stop_tree printed them, and lets it go on. One at a time,
# children first: when the leader of a process group dies while something in the group is still stopped, the kernel
# sends the whole group SIGHUP, which ends a script before it has tidied up. The leader must not have its SIGTERM
# earlier either, because on macOS a stopped process dies of it at once.
verify__terminate_stopped() {
  local pid
  for pid; do
    kill -TERM "$pid"
    kill -CONT "$pid"
  done 2>/dev/null
}

# HUP, INT or TERM during the shell tests: ends the tests and all they started, by force after 5 seconds, then dies of
# the same signal.
verify__stop_shell_tests() {
  local pid pids alive i=0 this_shell
  trap '' HUP INT TERM
  this_shell="$(verify__this_shell)"
  # A signal that arrives while bash forks can be pending in the copy too: only the shell that runs the tests acts.
  if [ -n "$this_shell" ] && [ "$this_shell" != "$VERIFY__SHELL_TEST_SHELL" ]; then exit 1; fi
  # shellcheck disable=SC2086
  pids="$(verify__stop_tree ${VERIFY__SHELL_TEST_PIDS[*]:-})"
  # SIGTERM first, so that a script can remove its files.
  # shellcheck disable=SC2086
  verify__terminate_stopped $pids
  while [ "$i" -lt 100 ]; do
    alive=0
    for pid in $pids; do ! kill -0 "$pid" 2>/dev/null || alive=1; done
    [ "$alive" -eq 1 ] || break
    sleep 0.05
    i=$((i + 1))
  done
  # shellcheck disable=SC2086
  kill -KILL $pids 2>/dev/null
  # What a test left without a parent is still in its process group.
  for pid in ${VERIFY__SHELL_TEST_PIDS[*]:-}; do kill -KILL -- "-$pid" 2>/dev/null; done
  if [ -n "$VERIFY__SHELL_TEST_TMP" ]; then
    # Twice: the script Gradle's daemon runs isn't under this one, and ends a moment after Gradle's client.
    rm -rf "$VERIFY__SHELL_TEST_TMP" 2>/dev/null
    sleep 1
    rm -rf "$VERIFY__SHELL_TEST_TMP"
  fi
  trap - "$1"
  kill -s "$1" "$VERIFY__SHELL_TEST_SHELL"
  exit 1
}

verify_collect() {
  if verify_ran build-logic; then verify_collect_tree build/reports reports; fi
}

verify_main "$@"
