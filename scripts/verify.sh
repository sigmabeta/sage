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
# unit-test (every module's JVM, Android host and plain JVM tests; fails if a module with test sources
# ran none, or nothing ran at all), android-compile (every module's assemble, release included, and
# androidDeviceTest compile), build-logic (sage-build-logic's own checks), shell-test (every
# scripts/tests and perfbench script test, plus the Gradle deviceScriptTest). Modules are found by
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
# really ran. A Gradle invocation that matches nothing succeeds, so success alone proves nothing.
verify_unit_tests() {
  # Stale results would mask a task that no longer runs; clearing them also makes Gradle execute the
  # tests again (from the build cache if the inputs are unchanged).
  find . -path ./.git -prune -o -type d -path '*/build/test-results' -prune -exec rm -rf -- {} + 2>/dev/null
  "$VERIFY_GRADLE" test jvmTest testAndroid --continue "${VERIFY_GRADLE_FLAGS[@]}" || return 1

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

# shell-test: every script test in the repo (scripts/tests/*.sh, and scripts/test/*.sh under any
# module, e.g. perfbench's), each of which must report a non-zero pass count; then the Gradle task
# that wires perfbench's script test into `check`.
# The test scripts are independent; a few run side by side and their output is reported in name
# order. Each starts with the stop signals at their defaults, as it did when run in the foreground.
verify_shell_tests() {
  local t trc passed ran=0 rc=0 i n jobs tmp any reaped j
  local -a tests slot_pid
  tests=(); n=0
  while IFS= read -r t; do tests[$n]="$t"; n=$((n + 1)); done \
    < <(find . -path ./.git -prune -o \( -path '*/scripts/tests/*-test.sh' -o -path '*/scripts/test/*-test.sh' -o -path './scripts/app-test/*-test.sh' \) -type f -print | grep -v '/build/' | sort)
  slot_pid=()
  if [ "$n" -eq 0 ]; then echo "error: no shell test found" >&2; return 1; fi
  jobs="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 1)"
  case "$jobs" in '' | *[!0-9]*) jobs=1 ;; esac
  [ "$jobs" -ge 1 ] || jobs=1
  [ "$jobs" -le 4 ] || jobs=4
  tmp="$(mktemp -d "${TMPDIR:-/tmp}/verify-shell-tests.XXXXXX")" || { echo "error: cannot make a temp directory" >&2; return 1; }
  j=0
  while [ "$j" -lt "$jobs" ]; do slot_pid[$j]=""; j=$((j + 1)); done
  i=0; any=0
  while [ "$i" -lt "$n" ] || [ "$any" = 1 ]; do
    j=0
    while [ "$j" -lt "$jobs" ]; do
      if [ -z "${slot_pid[$j]}" ] && [ "$i" -lt "$n" ]; then
        # A background job starts with SIGINT and SIGQUIT ignored; reset the stop signals so a test
        # that checks signal handling runs as it did in the foreground.
        ( perl -e '$SIG{$_} = "DEFAULT" for split " ", shift; exec @ARGV; die "exec: $!\n"' \
            "HUP INT QUIT PIPE ALRM TERM USR1 USR2" /bin/bash "${tests[$i]}" >"$tmp/$i.out" 2>&1
          echo $? >"$tmp/$i.rc" ) &
        slot_pid[$j]=$!
        i=$((i + 1))
      fi
      j=$((j + 1))
    done
    any=0; reaped=0
    j=0
    while [ "$j" -lt "$jobs" ]; do
      if [ -n "${slot_pid[$j]}" ]; then
        if kill -0 "${slot_pid[$j]}" 2>/dev/null; then
          any=1
        else
          wait "${slot_pid[$j]}" 2>/dev/null || true
          slot_pid[$j]=""
          reaped=1
        fi
      fi
      j=$((j + 1))
    done
    [ "$reaped" -eq 1 ] || [ "$any" -eq 0 ] || sleep 0.05
  done
  i=0
  while [ "$i" -lt "$n" ]; do
    t="${tests[$i]}"
    echo "== $t"
    trc=1
    [ ! -f "$tmp/$i.rc" ] || trc="$(cat "$tmp/$i.rc")"
    if [ "$trc" -ne 0 ]; then
      cat "$tmp/$i.out"
      echo "error: $t failed" >&2
      rc=1
    else
      tail -3 "$tmp/$i.out"
      passed="$(sed -n 's/.*: \([0-9][0-9]*\) passed, 0 failed.*/\1/p' "$tmp/$i.out" | tail -1)"
      if [ -z "$passed" ] || [ "$passed" -le 0 ]; then
        echo "error: $t did not report any passing test" >&2
        rc=1
      fi
    fi
    ran=$((ran + 1))
    i=$((i + 1))
  done
  rm -rf "$tmp"
  echo "shell tests run: $ran"
  "$VERIFY_GRADLE" deviceScriptTest "${VERIFY_GRADLE_FLAGS[@]}" || rc=1
  return "$rc"
}

verify_collect() {
  if verify_ran build-logic; then verify_collect_tree build/reports reports; fi
}

verify_main "$@"
