#!/usr/bin/env bash
#
# harness-test.sh — tests for scripts/app-test/harness.sh and its stub ./gradlew.
#
# Three kinds of check:
#   the harness   each assertion, the counters, the golden compare (and that update mode is off
#                 unless asked), app_test_new_app, app_test_stub, app_test_run.
#   the stub      stubs/gradlew records its arguments and exits with the status the test chooses.
#   the example   the worked example in README.md, extracted and run as a real app test against a
#                 scratch app that sources this repo's real scripts/verify-lib.sh. The documentation
#                 is therefore tested, not just written.
#
# Nothing outside the mktemp directory is touched: HOME is a throwaway too.
#
# Usage: /bin/bash scripts/app-test/harness-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"

# shellcheck source=/dev/null
. "$HERE/harness.sh"
app_test_init "$REPO"

# The library the example runs against: a copy of this repo's scripts, so the example does not depend
# on the SAGE checkout's git state (and its submodule warning is deterministic).
APP_TEST_SAGE="$APP_TEST_TMP/sage"
mkdir -p "$APP_TEST_SAGE"
cp -R "$REPO/scripts" "$APP_TEST_SAGE/scripts"

# failures <assertion…>: run an assertion in a subshell and print how many failures it counted, so a
# check that must fail can be checked.
failures() { ( PASSED=0; FAILED=0; "$@" >/dev/null 2>&1; printf '%s' "$FAILED" ); }

# ---- the assertions --------------------------------------------------------------------------------
assert_eq "assert_eq: equal strings pass" "a b" "a b"
assert_eq "assert_eq: a difference fails" 1 "$(failures assert_eq what a b)"
assert_ne "assert_ne: different strings pass" "a" "b"
assert_eq "assert_ne: an equal pair fails" 1 "$(failures assert_ne what a a)"
assert_contains "assert_contains: a substring passes" "hello world" "lo wo"
assert_eq "assert_contains: a missing substring fails" 1 "$(failures assert_contains what "hello" "bye")"
assert_not_contains "assert_not_contains: a missing substring passes" "hello" "bye"
assert_eq "assert_not_contains: a substring fails" 1 "$(failures assert_not_contains what "hello" "ell")"
assert_rc "assert_rc: equal codes pass" 2 2
assert_eq "assert_rc: different codes fail" 1 "$(failures assert_rc what 0 1)"
assert_file "assert_file: an existing file passes" "$REPO/scripts/verify-lib.sh"
assert_eq "assert_file: a missing file fails" 1 "$(failures assert_file what "$APP_TEST_TMP/nope")"
assert_no_file "assert_no_file: a missing file passes" "$APP_TEST_TMP/nope"
assert_eq "assert_no_file: an existing file fails" 1 "$(failures assert_no_file what "$REPO/scripts/verify-lib.sh")"

# ---- the counters and the summary ------------------------------------------------------------------
assert_eq "ok and bad count what they are given" "2 1" "$( PASSED=0; FAILED=0; ok; ok; bad x 2>/dev/null; printf '%s %s' "$PASSED" "$FAILED" )"
assert_eq "the summary exits 0 when nothing failed" 0 "$( ( PASSED=0; FAILED=0; app_test_summary x ) >/dev/null 2>&1; echo $? )"
assert_eq "the summary exits 1 when something failed" 1 "$( ( PASSED=0; FAILED=0; bad x; app_test_summary x ) >/dev/null 2>&1; echo $? )"
assert_eq "the summary reports the counts" "x: 2 passed, 1 failed" "$( ( PASSED=0; FAILED=0; ok; ok; bad y; app_test_summary x ) 2>/dev/null )"

# ---- goldens ---------------------------------------------------------------------------------------
APP_TEST_GOLDEN="$APP_TEST_TMP/golden"
mkdir -p "$APP_TEST_GOLDEN"
assert_eq "golden: a missing golden fails" 1 "$(failures assert_golden absent "text")"
( APP_TEST_UPDATE_GOLDEN=1 assert_golden written "hello" >/dev/null 2>&1 )
assert_eq "golden: update mode writes the file" "hello" "$(cat "$APP_TEST_GOLDEN/written.txt" 2>/dev/null)"
assert_eq "golden: a match passes" 0 "$(failures assert_golden written "hello")"
assert_eq "golden: a difference fails" 1 "$(failures assert_golden written "bye")"
assert_eq "golden: update mode is off by default" "hello" "$(cat "$APP_TEST_GOLDEN/written.txt")"
assert_eq "golden: the default filter drops timings" "done in Ns" "$(printf 'done in 12s\n' | app_test_normalise)"
assert_eq "golden: the default filter drops the summary date" \
  "Verification summary — DATE" "$(printf 'Verification summary — 2026-01-02 03:04:05\n' | app_test_normalise)"
assert_eq "golden: the default filter hides the scratch path" \
  "<TMP>/app" "$(printf '%s/app\n' "$APP_TEST_TMP" | app_test_normalise)"

# ---- the stub gradlew ------------------------------------------------------------------------------
STUB="$HERE/stubs/gradlew"
stub_case="$APP_TEST_TMP/gradlew-case"
mkdir -p "$stub_case"
run_stub() { ( cd "$stub_case" && "$@" >/dev/null 2>&1; echo $? ); }
assert_eq "stub gradlew: exits 0 by default" 0 "$(run_stub env STUB_DIR="$stub_case" "$STUB" a b c)"
assert_eq "stub gradlew: records its arguments" "gradlew a b c" "$(cat "$stub_case/gradle.log")"
assert_eq "stub gradlew: a configurable status" 7 "$(run_stub env STUB_DIR="$stub_case" STUB_GRADLE_RC=7 "$STUB" x)"
assert_eq "stub gradlew: a named task fails" 1 "$(run_stub env STUB_DIR="$stub_case" STUB_FAIL=lint "$STUB" lint)"
assert_eq "stub gradlew: a named task skips" 3 "$(run_stub env STUB_DIR="$stub_case" STUB_SKIP=web "$STUB" web)"
assert_no_file "stub gradlew: leaves no reports unless asked" "$stub_case/mod-a"
run_stub env STUB_DIR="$stub_case" STUB_REPORTS=1 "$STUB" reports >/dev/null
assert_file "stub gradlew: STUB_REPORTS leaves a module's reports" "$stub_case/mod-a/build/reports/tests/index.html"
assert_file "stub gradlew: …its JUnit XML" "$stub_case/mod-a/build/test-results/test/TEST-a.xml"
assert_file "stub gradlew: …Paparazzi output" "$stub_case/mod-a/build/paparazzi/failures/diff.png"
run_stub env STUB_DIR="$stub_case" STUB_OUTPUTS="apps/android/build/outputs/apk/debug/app-debug.apk" "$STUB" apk >/dev/null
assert_file "stub gradlew: STUB_OUTPUTS creates the files a build would leave" \
  "$stub_case/apps/android/build/outputs/apk/debug/app-debug.apk"

# ---- the worked example in README.md: the app it tests --------------------------------------------
snippet() { # <marker-name>: the fenced block between <!-- <name>:start --> and <!-- <name>:end -->
  awk -v on="<!-- $1:start -->" -v off="<!-- $1:end -->" \
    '$0 == on { go = 1; next } $0 == off { go = 0 } go && !/^```/' "$HERE/README.md"
}
assert_ne "README: the wrapper example is there" "" "$(snippet example-wrapper)"
assert_ne "README: the test example is there" "" "$(snippet example-test)"

example="$APP_TEST_TMP/example"
mkdir -p "$example/scripts/ci" "$example/scripts/tests"
snippet example-wrapper >"$example/scripts/ci/verify.sh"
snippet example-test >"$example/scripts/tests/verify-test.sh"
chmod +x "$example/scripts/ci/verify.sh" "$example/scripts/tests/verify-test.sh"
ln -s "$APP_TEST_SAGE" "$example/sage"     # the example sources the harness through the submodule, as an app does

# ---- the scratch app -------------------------------------------------------------------------------
APP_TEST_ROOT="$example"
APP_TEST_VERIFY="scripts/ci/verify.sh"
app_test_new_app structure
assert_file "new_app: the wrapper is copied to its place" "$APP/scripts/ci/verify.sh"
assert_eq "new_app: sage is linked to the checkout" 1 "$([ -L "$APP/sage" ] && echo 1 || echo 0)"
assert_file "new_app: the stub gradlew is in place" "$APP/gradlew"
assert_eq "new_app: the app is a clean git repository" "" "$(git -C "$APP" status --porcelain)"
app_test_stub scripts/ci/task.sh STUB_TASK_RC
assert_eq "app_test_stub: exits with its variable" 5 "$(STUB_TASK_RC=5 "$APP/scripts/ci/task.sh" >/dev/null 2>&1; echo $?)"
assert_contains "app_test_stub: records its arguments" "$(cat "$APP_TEST_CALLS")" "task.sh"
/bin/rm -f "$APP_TEST_CALLS"
assert_eq "app_test_stub: the stub is committed, so the tree stays clean" "" "$(git -C "$APP" status --porcelain)"
app_test_run_in "$APP" -- --list
assert_rc "app_test_run_in: runs in another app root" 0 "$RC"
assert_contains "app_test_run_in: the example's wrapper lists its tasks" "$OUT" "device"
assert_eq "app_test_run_in: stdout and stderr are kept apart" "" "$ERR"

app_test_new_app copied --sage-copy
assert_file "new_app --sage-copy: the runner is a real file" "$APP/sage/scripts/verify-lib.sh"
assert_eq "new_app --sage-copy: no symlink" 0 "$([ -L "$APP/sage" ] && echo 1 || echo 0)"
app_test_new_app nosage --no-sage
assert_no_file "new_app --no-sage: no sage at all" "$APP/sage"

# ---- the worked example in README.md: run it -------------------------------------------------------
out="$(cd "$example" && /bin/bash scripts/tests/verify-test.sh 2>&1)"; rc=$?
if [ "$rc" -ne 0 ]; then printf '%s\n' "$out" >&2; fi
assert_eq "the README's worked example passes" 0 "$rc"
assert_contains "…and reports its own count" "$out" "0 failed"
passed="$(printf '%s\n' "$out" | sed -n 's/.*: \([0-9][0-9]*\) passed, 0 failed.*/\1/p' | tail -1)"
assert_eq "…with a non-zero pass count" 1 "$([ "${passed:-0}" -gt 0 ] && echo 1 || echo 0)"

app_test_summary
