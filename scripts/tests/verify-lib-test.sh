#!/usr/bin/env bash
#
# verify-lib-test.sh — tests for scripts/verify-lib.sh without a build, a device or a network.
#
# Writes wrappers the way an app writes its own verify script, runs them against a stub `./gradlew`
# and a stub `rm` in a throwaway app root with a throwaway HOME, under /bin/bash (macOS's is 3.2,
# the oldest the library has to run on). Nothing outside the mktemp directory is ever deleted: the
# stub `rm` records each call and only really deletes inside it, so a missing guard shows up as a
# recorded call, not as damage. The path functions are also exercised directly.
#
# Two kinds of check:
#   golden   the run's whole output (exit code, stdout, summary.txt) must equal golden/<case>.txt,
#            with times and dates normalised. UPDATE_GOLDEN=1 rewrites them; review the diff.
#   direct   everything else, asserted in place.
#
# Usage: /bin/bash scripts/tests/verify-lib-test.sh      run every check
#        VERIFY_LIB_UNDER_TEST=<file> ...                run against another copy of the library
#                                                        (used to show the guard tests catch a broken guard)
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
LIB="${VERIFY_LIB_UNDER_TEST:-$SCRIPTS/verify-lib.sh}"
DOC="$SCRIPTS/verify-lib.md"
GOLDEN="$HERE/golden"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"                # a throwaway HOME: nothing below may touch the real one
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_file() { if [ -e "$2" ]; then ok; else bad "$1: missing $2"; fi; }
assert_no_file() { if [ -e "$2" ]; then bad "$1: unexpected $2"; else ok; fi; }

if [ ! -f "$LIB" ]; then
  echo "FAIL: library not found: $LIB" >&2
  exit 1
fi
# shellcheck source=/dev/null
. "$LIB"
# (a library from before the marker existed still gets run in full, so the new checks fail by name)
VERIFY__MARKER="${VERIFY__MARKER:-.verify-lib-output}"

# ---- path resolution -------------------------------------------------------
P="$TMP/paths"
mkdir -p "$P/a/b" "$P/other"
ln -s a/b "$P/lnk"
ln -s "$P/a" "$P/abs"
ln -s nowhere "$P/dang"
ln -s l2 "$P/l1"
ln -s l1 "$P/l2"
ln -s ../other "$P/a/up"

res() { (cd "$P" && verify_resolve_path "$1"); }
assert_eq "resolve relative" "$P/a" "$(res a)"
assert_eq "resolve trailing slash" "$P/a/b" "$(res a/b/)"
assert_eq "resolve repeated slashes" "$P/a/b" "$(res a//b///)"
assert_eq "resolve dot and dotdot" "$P/a/b" "$(res a/../a/./b)"
assert_eq "resolve dot alone" "$P" "$(res .)"
assert_eq "resolve dotdot alone" "$TMP" "$(res ..)"
assert_eq "resolve symlink, not-yet-existing tail" "$P/a/b/c/d" "$(res lnk/c/d)"
assert_eq "resolve dotdot after a symlink goes up the target, not the link" "$P/a" "$(res lnk/..)"
assert_eq "resolve symlink whose target has dotdot" "$P/other" "$(res a/up)"
assert_eq "resolve absolute symlink" "$P/a/b" "$(res abs/b)"
assert_eq "resolve dangling symlink follows its target name" "$P/nowhere/y" "$(res dang/y)"
assert_eq "resolve not-yet-existing with dotdot" "$P/x" "$(res missing/deeper/../../x)"
assert_eq "resolve logical tmp path to physical" "$P/a" "$(verify_resolve_path "$TMP_LOGICAL/paths/a")"
assert_eq "resolve root" "/" "$(verify_resolve_path /)"
assert_eq "resolve double slash" "/" "$(verify_resolve_path //)"
assert_eq "resolve dotdot above root" "/" "$(verify_resolve_path /../..)"
assert_eq "resolve is independent of the caller's cwd" "$P/a" "$(cd / && verify_resolve_path "$P/a/../a")"
if (cd "$P" && verify_resolve_path l1 >/dev/null 2>&1); then bad "symlink loop must fail to resolve"; else ok; fi

# ---- the guard, called directly -------------------------------------------
G="$TMP/guard"
mkdir -p "$G/app/build" "$G/home/proj" "$G/sibling"
ln -s "$G/app" "$G/to-app"
ln -s "$G/home" "$G/to-home"
ln -s "$G/app/build" "$G/to-build"
VERIFY_ROOT="$G/app"
SAVED_HOME="$HOME"
HOME="$G/home"

guard_refuses() { # name out
  if (cd "$VERIFY_ROOT" && verify_guard_out "$2" >/dev/null 2>&1); then bad "guard: $1 ('$2') must be refused"; else ok; fi
}
guard_allows() {
  if (cd "$VERIFY_ROOT" && verify_guard_out "$2" >/dev/null 2>&1); then ok; else bad "guard: $1 ('$2') must be allowed"; fi
}
guard_refuses "empty" ""
guard_refuses "root" "/"
guard_refuses "root with slashes" "//"
guard_refuses "root via dotdot" "/../.."
guard_refuses "home" "$G/home"
guard_refuses "home trailing slash" "$G/home/"
guard_refuses "home via dot segments" "$G/home/proj/.."
guard_refuses "home via symlink" "$G/to-home"
guard_refuses "repo" "$G/app"
guard_refuses "repo, relative dot" "."
guard_refuses "repo, relative trailing slash" "./"
guard_refuses "repo via build/.." "build/.."
guard_refuses "repo via symlink" "$G/to-app"
guard_refuses "build" "build"
guard_refuses "build trailing slash" "build/"
guard_refuses "build via dot segments" "./build/./"
guard_refuses "build via symlink" "$G/to-build"
guard_refuses "ancestor of repo" "$G"
guard_refuses "ancestor of repo, relative" ".."
guard_refuses "ancestor of repo, trailing slash" "../"
guard_refuses "ancestor of repo, symlinked path" "$TMP_LOGICAL/guard"
guard_refuses "ancestor of home" "$G"
guard_refuses "ancestor of repo, not-yet-existing tail" "$G/missing/.."
guard_refuses "a path that cannot be resolved" "$P/l1"
guard_allows "default output" "build/verification"
guard_allows "default output with dot segments" "./build/../build/verification/"
guard_allows "not-yet-existing nested output" "build/a/b/c"
guard_allows "outside the repo, in a sibling" "$G/sibling/out"
guard_allows "outside the repo, relative" "../sibling/out"
guard_allows "inside home but not home" "$G/home/out"
guard_allows "similar name that is not an ancestor" "$G/app2"
HOME=""
guard_allows "empty HOME does not refuse everything" "build/verification"
guard_refuses "empty HOME still refuses the repo" "."
HOME="$SAVED_HOME"

# ---- the guard: identity, not just spelling --------------------------------
# Each protected directory carries a marker (which would otherwise make it wipeable), so these
# checks can only pass through the identity comparison.
for d in "$G/app" "$G/home" "$G" "$G/app/build" "$G/app/sub" "$G/home/proj"; do mkdir -p "$d"; : >"$d/$VERIFY__MARKER"; done
# On a case-insensitive filesystem (macOS default) `/users/x` is HOME `/Users/x`; no string
# comparison sees that. Only runs where the filesystem folds case.
mkdir -p "$TMP/CaseProbe"
if [ -d "$TMP/caseprobe" ]; then
  VERIFY_ROOT="$G/app"; HOME="$G/home"
  guard_refuses "case: upper-cased repo" "$G/APP"
  guard_refuses "case: upper-cased home" "$G/HOME"
  guard_refuses "case: <root>/Build" "$G/app/Build"
  guard_refuses "case: <root>/BUILD with trailing slash" "$G/APP/BUILD/"
  guard_refuses "case: upper-cased ancestor of the repo" "$TMP/GUARD"
  guard_refuses "case: relative upper-cased ancestor" "../../GUARD"
  HOME="$SAVED_HOME"
else
  echo "note: case-sensitive filesystem, case-folding checks skipped"
fi

# The same property without case folding: a spelling the string comparison cannot equate (`x/..`)
# is still caught because the kernel says it is the same directory. Resolution is replaced by the
# raw string here, as the old macOS fallback did, so only the identity check can refuse.
mkdir -p "$G/app/sub" "$G/home/proj"
raw_guard_refuses() { # name out
  if (
    cd "$G/app" || exit 99
    verify_resolve_path() { printf '%s\n' "$1"; }
    VERIFY_ROOT="$G/app"; HOME="$G/home"
    verify_guard_out "$2" >/dev/null 2>&1
  ); then bad "identity: $1 ('$2') must be refused even when spelling differs"; else ok; fi
}
raw_guard_refuses "repo spelled with .." "$G/app/sub/.."
raw_guard_refuses "home spelled with .." "$G/home/proj/.."
raw_guard_refuses "<root>/build spelled with .." "$G/app/sub/../build"
raw_guard_refuses "an ancestor of the repo" "$G/app/sub/../.."
raw_guard_refuses "an ancestor of home" "$G/home/proj/../.."
raw_guard_refuses "the filesystem root" "$G/../../../../../../../../../../.."
for d in "$G/app" "$G/home" "$G" "$G/app/build" "$G/app/sub" "$G/home/proj"; do /bin/rm -f "$d/$VERIFY__MARKER"; done

# ---- the guard: only wipe what is recognisably disposable ------------------
mkdir -p "$G/app/apps" "$G/app/.git" "$G/app/sage" "$G/home/Documents" "$G/emptydir" "$G/marked" "$G/old" "$G/notold" \
  "$G/elsewhere" "$G/elsewhere-marked" "$G/app3/build" "$G/app4/build"
echo x >"$G/app/apps/f"; echo x >"$G/app/.git/HEAD"; echo x >"$G/app/sage/f"; echo x >"$G/home/Documents/f"
echo x >"$G/marked/f"; : >"$G/marked/$VERIFY__MARKER"
printf 'Verification summary — 2020-01-01 00:00:00\nrest\n' >"$G/old/summary.txt"; echo x >"$G/old/other"
printf 'Something else\n' >"$G/notold/summary.txt"
echo x >"$G/afile"; ln -s "$G/afile" "$G/tofile"
echo x >"$G/elsewhere/user-file"
echo x >"$G/elsewhere-marked/f"; : >"$G/elsewhere-marked/$VERIFY__MARKER"
ln -s "$G/elsewhere" "$G/app3/build/verification"
ln -s "$G/elsewhere-marked" "$G/app4/build/verification"
mkdir -p "$G/app/build/verification"; echo x >"$G/app/build/verification/leftover"

VERIFY_ROOT="$G/app"; HOME="$G/home"
guard_refuses "wipe: a source directory" "apps"
guard_refuses "wipe: .git" ".git"
guard_refuses "wipe: the submodule directory" "sage"
guard_refuses "wipe: a folder inside home" "$G/home/Documents"
guard_refuses "wipe: a non-empty folder with no marker" "$G/notold"
guard_refuses "wipe: a summary.txt that is not ours" "$G/notold"
guard_refuses "wipe: an existing file" "$G/afile"
guard_refuses "wipe: a symlink to a file" "$G/tofile"
guard_allows "wipe: a path that does not exist" "$G/does/not/exist"
guard_allows "wipe: an empty directory" "$G/emptydir"
guard_allows "wipe: a folder with our marker" "$G/marked"
guard_allows "wipe: a folder an older script made (summary.txt)" "$G/old"
guard_allows "wipe: the default output, whatever is in it" "build/verification"
guard_allows "wipe: the default output spelled differently" "./build/../build/verification/"
# The default's special status is about where it leads.
VERIFY_ROOT="$G/app3"
guard_refuses "wipe: default output that is a symlink to someone's directory" "build/verification"
VERIFY_ROOT="$G/app4"
guard_allows "wipe: default output that is a symlink to a marked folder" "build/verification"
VERIFY_ROOT="$G/app"
# The always-refused list wins over a marker.
: >"$G/app/$VERIFY__MARKER"; : >"$G/home/$VERIFY__MARKER"; : >"$G/$VERIFY__MARKER"; : >"$G/app/build/$VERIFY__MARKER"
guard_refuses "marker does not unlock the repo" "$G/app"
guard_refuses "marker does not unlock home" "$G/home"
guard_refuses "marker does not unlock an ancestor of the repo" "$G"
guard_refuses "marker does not unlock <root>/build" "build"
/bin/rm -f "$G/app/$VERIFY__MARKER" "$G/home/$VERIFY__MARKER" "$G/$VERIFY__MARKER" "$G/app/build/$VERIFY__MARKER"
# The message says why and how to go on.
msg="$(cd "$G/app" && verify_guard_out apps 2>&1 >/dev/null)"
assert_contains "wipe refusal says why" "$msg" "does not look like the output of an earlier run"
assert_contains "wipe refusal says how to proceed" "$msg" "emove it yourself"
assert_contains "wipe refusal names the setting" "$msg" "VERIFY_OUT"
HOME="$SAVED_HOME"

# ---- wrappers --------------------------------------------------------------
# The pre-source check an app wrapper needs, taken straight out of the docs so the documented text
# is what is tested.
precheck_snippet() {
  awk '/<!-- precheck:start -->/ {on=1; next} /<!-- precheck:end -->/ {on=0} on && !/^```/' "$DOC"
}

# new_case <name>: a fresh app root with the library at sage/scripts/verify-lib.sh, stub commands,
# and a wrapper at scripts/ci/verify.sh.
new_case() {
  CASE="$1"
  WRAPPER_EXTRA=""
  CASE_DIR="$TMP/$CASE"
  ROOT="$CASE_DIR/app"
  export STUB_DIR="$CASE_DIR/stub"
  export STUB_RM_SAFE="$CASE_DIR"
  mkdir -p "$ROOT/scripts/ci" "$ROOT/sage/scripts" "$STUB_DIR" "$CASE_DIR/bin" "$CASE_DIR/home"
  cp "$LIB" "$ROOT/sage/scripts/verify-lib.sh"
  cp "$HERE/stubs/gradlew" "$ROOT/gradlew"
  cp "$HERE/stubs/rm" "$CASE_DIR/bin/rm"
  chmod +x "$ROOT/gradlew" "$CASE_DIR/bin/rm"
  unset STUB_FAIL STUB_SKIP VERIFY_OUT
  write_wrapper
}

write_wrapper() {
  {
    cat <<'EOF'
#!/usr/bin/env bash
#
# verify.sh — demo wrapper.
#
# Usage:
#   scripts/ci/verify.sh            # run everything
#
EOF
    echo 'set -uo pipefail'
    precheck_snippet
    cat <<'EOF'

VERIFY_ROOT="$ROOT"
VERIFY_TASKS=(
  "ktlint|gradle|ktlintCheck --continue"
  "unit|gradle|test --continue"
  "shot|fn|app_shot"
  "web|gradle|webTask"
  "apk|gradle|assemble"
  "tool|shell|echo hi there"
  "device|fn|app_device"
)
VERIFY_OPT_IN="web device"
VERIFY_HEAVY="apk web"
VERIFY_FLAGS=("--web|web")
CORPUS=""

app_shot() { echo "shot"; return "${APP_SHOT_RC:-0}"; }
app_device() { echo "device on ${CORPUS}"; return 0; }
verify_option() {
  case "$1" in
    --corpus)
      [ $# -ge 2 ] || { echo "--corpus needs a directory" >&2; exit 2; }
      CORPUS="$2"; VERIFY_CONSUMED=2; verify_enable device ;;
    *) return 1 ;;
  esac
}
verify_validate() {
  if verify_is_selected device && [ -z "$CORPUS" ]; then
    echo "the device task needs --corpus <dir>" >&2; return 1
  fi
}
verify_collect() {
  if verify_ran apk; then mkdir -p "$VERIFY_OUT_DIR/apk"; echo apk >"$VERIFY_OUT_DIR/apk/app.apk"; fi
  if verify_ran shot; then verify_collect_tree build/paparazzi paparazzi; fi
}
verify_describe() {
  verify_desc apk "the APK"
  verify_desc paparazzi "screenshot diff images"
}
EOF
    echo "$WRAPPER_EXTRA"
    echo 'verify_main "$@"'
  } >"$ROOT/scripts/ci/verify.sh"
  chmod +x "$ROOT/scripts/ci/verify.sh"
}

# run_case [args…]: runs the wrapper from the app root; sets RC, OUT_TXT, ERR_TXT.
run_case() {
  (
    cd "$ROOT" || exit 99
    PATH="$CASE_DIR/bin:$PATH" /bin/bash scripts/ci/verify.sh "$@"
  ) >"$CASE_DIR/stdout" 2>"$CASE_DIR/stderr" </dev/null
  RC=$?
  OUT_TXT="$(cat "$CASE_DIR/stdout")"
  ERR_TXT="$(cat "$CASE_DIR/stderr")"
}

gradle_log() { cat "$STUB_DIR/gradle.log" 2>/dev/null || true; }

normalise() { # time, date and case-dir noise out of a captured run
  sed -E \
    -e "s# in [0-9]+s# in Ns#" \
    -e "s# +[0-9]+s\$# Ns#" \
    -e "s#^Verification summary — .*#Verification summary — DATE#" \
    -e "s#$CASE_DIR#<CASE>#g"
}

assert_golden() { # name — compares exit code + normalised stdout + stderr + summary.txt
  local name="$1" got
  got="$(
    echo "exit: $RC"
    echo "--- stdout"
    printf '%s\n' "$OUT_TXT" | normalise
    echo "--- stderr"
    printf '%s\n' "$ERR_TXT" | normalise
    echo "--- summary.txt"
    normalise <"$ROOT/build/verification/summary.txt" 2>/dev/null
    echo "--- files"
    (cd "$ROOT/build/verification" 2>/dev/null && find . -type f | LC_ALL=C sort)
  )"
  if [ -n "${UPDATE_GOLDEN:-}" ]; then
    printf '%s\n' "$got" >"$GOLDEN/$name.txt"
    ok
  elif [ ! -f "$GOLDEN/$name.txt" ]; then
    bad "golden/$name.txt is missing (UPDATE_GOLDEN=1 writes it)"
  else
    local want
    want="$(cat "$GOLDEN/$name.txt")"
    if [ "$want" = "$got" ]; then ok; else
      bad "golden $name differs:"$'\n'"$(diff <(printf '%s\n' "$want") <(printf '%s\n' "$got") || true)"
    fi
  fi
}

# ---- a mixed run: pass, fail, skip ----------------------------------------
new_case mixed
export STUB_FAIL="test" STUB_SKIP="webTask" APP_SHOT_RC=3
run_case --web
unset APP_SHOT_RC
assert_eq "mixed: a failing task fails the run" "1" "$RC"
assert_golden mixed
assert_contains "mixed: summary says OVERALL: FAIL" "$(cat "$ROOT/build/verification/summary.txt")" "OVERALL: FAIL"
assert_file "mixed: reports collated per module" "$ROOT/build/verification/reports/mod-a/tests/index.html"
assert_file "mixed: test results collated" "$ROOT/build/verification/test-results/mod-a/TEST-a.xml"
assert_file "mixed: task hook artifacts collated" "$ROOT/build/verification/apk/app.apk"
assert_file "mixed: paparazzi output collated when the task ran" "$ROOT/build/verification/paparazzi/mod-a/failures/diff.png"
assert_no_file "mixed: the submodule's own build is pruned" "$ROOT/build/verification/reports/sage"
assert_contains "mixed: gradle gets the task args then the shared flags" "$(gradle_log)" "gradlew ktlintCheck --continue --build-cache --console=plain"
assert_contains "mixed: a non-opt-in task exiting 3 is FAIL, not SKIP" "$(grep -E '^  shot ' "$ROOT/build/verification/summary.txt")" "FAIL"
assert_contains "mixed: an opt-in task exiting 3 is SKIP" "$(grep -E '^  web ' "$ROOT/build/verification/summary.txt")" "SKIP"
assert_contains "mixed: shell tasks run as written" "$(cat "$ROOT/build/verification/logs/tool.log")" "hi there"
assert_contains "mixed: fn tasks run in the wrapper's shell, output logged" "$(cat "$ROOT/build/verification/logs/shot.log")" "shot"

new_case passing
export STUB_SKIP="webTask"
run_case --web
assert_eq "passing run exits 0 (an opt-in skip is not a failure)" "0" "$RC"
assert_contains "passing run says so" "$OUT_TXT" "all verification tasks passed"
assert_contains "an opt-in task exiting 3 is SKIP" "$(grep -E '^  web ' "$ROOT/build/verification/summary.txt")" "SKIP"
assert_contains "skip is flagged as a warning in the summary" "$(cat "$ROOT/build/verification/summary.txt")" "WARNING: web was skipped"
assert_golden passing

new_case skip-mandatory
export STUB_SKIP="test"
run_case unit ktlint
assert_eq "a mandatory gradle task exiting 3 fails the run" "1" "$RC"
assert_contains "…and is reported FAIL" "$(grep -E '^  unit ' "$ROOT/build/verification/summary.txt")" "FAIL"
assert_contains "…and the summary says OVERALL: FAIL" "$(cat "$ROOT/build/verification/summary.txt")" "OVERALL: FAIL"
unset STUB_SKIP

# ---- naming failing tests --------------------------------------------------
new_case failing-tests
WRAPPER_EXTRA='fail_xml() {
  mkdir -p mod-a/build/test-results/test apps/b/build/test-results/test "mods/with space/build/test-results/test"
  cat >mod-a/build/test-results/test/TEST-com.example.FooTest.xml <<XML
<testsuite name="com.example.FooTest" tests="3" failures="1" errors="1">
  <testcase name="passes" classname="com.example.FooTest" time="0.1"/>
  <testcase name="explodes" classname="com.example.FooTest" time="0.2">
    <failure message="expected 1 but got 2&#10;at Foo.kt:1" type="AssertionError">stack trace</failure>
  </testcase>
  <testcase name="errors" classname="com.example.FooTest" time="0.3">
    <error message="boom" type="RuntimeException">trace</error>
  </testcase>
  <testcase name="prints OVERALL: PASS" classname="com.example.FooTest" time="0.1">
    <failure message="no OVERALL: PASS in the output">trace</failure>
  </testcase>
</testsuite>
XML
  cat >apps/b/build/test-results/test/TEST-B.xml <<XML
<testsuite><testcase name="bFails" classname="apps.B"><failure message="bad b"/></testcase></testsuite>
XML
  cat >"mods/with space/build/test-results/test/TEST-space.xml" <<XML
<testsuite><testcase name="spaceFails" classname="Spaced"><failure message="space ok"/></testcase></testsuite>
XML
  return 1
}
VERIFY_TASKS=("unit|fn|fail_xml")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
run_case unit
assert_eq "failing test: the run fails" "1" "$RC"
assert_contains "the failing test is named under its FAIL line" "$OUT_TXT" "mod-a  com.example.FooTest > explodes: expected 1 but got 2"
assert_contains "an error is named too" "$OUT_TXT" "mod-a  com.example.FooTest > errors: boom"
assert_contains "a failure from another module is named with its module path" "$OUT_TXT" "apps/b  apps.B > bFails: bad b"
assert_contains "a module path with a space is handled" "$OUT_TXT" "mods/with space  Spaced > spaceFails: space ok"
assert_not_contains "only the first line of the failure message is shown" "$OUT_TXT" "at Foo.kt:1"
assert_not_contains "a passing test is not named" "$OUT_TXT" "passes"
assert_contains "a test that mentions the verdict line is named without its colon" "$OUT_TXT" \
  "mod-a  com.example.FooTest > prints OVERALL PASS: no OVERALL PASS in the output"
assert_eq "…so the summary has one verdict line" "OVERALL: FAIL" "$(grep 'OVERALL:' "$ROOT/build/verification/summary.txt")"
assert_contains "the failing tests are repeated in summary.txt" \
  "$(cat "$ROOT/build/verification/summary.txt")" "mod-a  com.example.FooTest > explodes: expected 1 but got 2"
assert_contains "…and the summary keeps the OVERALL: line" \
  "$(cat "$ROOT/build/verification/summary.txt")" "OVERALL: FAIL"

new_case no-xml-failure
WRAPPER_EXTRA='boom_task() {
  i=1
  while [ $i -le 12 ]; do printf "compile line %02d\n" "$i"; i=$((i+1)); done
  return 1
}
VERIFY_TASKS=("boom|fn|boom_task")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
run_case boom
assert_eq "no XML failure: the run fails" "1" "$RC"
assert_contains "no XML failure: says so" "$OUT_TXT" "no failing test in JUnit XML; excerpt from the log:"
assert_contains "no XML failure: prints the last lines of the log" "$OUT_TXT" "compile line 12"
assert_contains "no XML failure: starts ten lines from the end" "$OUT_TXT" "compile line 03"
assert_not_contains "no XML failure: leaves earlier lines out" "$OUT_TXT" "compile line 02"
assert_contains "no XML failure: repeated in summary.txt" \
  "$(cat "$ROOT/build/verification/summary.txt")" "compile line 12"

new_case gradle-failure-log
WRAPPER_EXTRA='gradle_compile_fail() {
  cat <<LOG
e: file:///src/Foo.kt:10:5 Unresolved reference: nope
e: file:///src/Foo.kt:11:9 Unresolved reference: other
e: file:///src/Foo.kt:12:1 Unresolved reference: third
e: file:///src/Foo.kt:13:2 Unresolved reference: fourth
* What went wrong:
Execution failed for task app:compileDebugKotlin.
> A failure occurred while executing the compiler runner.
   > Compilation error. See log for more details
* Try:
> Run with --info or --debug option to get more log output.
> Run with --scan to get full insights.
> Get more help at https://help.gradle.org.
BUILD FAILED in 5s
7 actionable tasks: 2 executed, 5 up-to-date
Configuration cache entry stored.
LOG
  return 1
}
VERIFY_TASKS=("compile|fn|gradle_compile_fail")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
run_case compile
assert_eq "gradle log: the run fails" "1" "$RC"
assert_contains "gradle log: uses the excerpt header" "$OUT_TXT" "no failing test in JUnit XML; excerpt from the log:"
assert_contains "gradle log: prints Kotlin compiler errors first" "$OUT_TXT" "e: file:///src/Foo.kt:10:5 Unresolved reference: nope"
assert_contains "gradle log: prints a few compiler errors" "$OUT_TXT" "e: file:///src/Foo.kt:12:1 Unresolved reference: third"
assert_not_contains "gradle log: caps the compiler errors" "$OUT_TXT" "Unresolved reference: fourth"
assert_contains "gradle log: prints the What went wrong block" "$OUT_TXT" "* What went wrong:"
assert_contains "gradle log: prints the failing task" "$OUT_TXT" "Execution failed for task app:compileDebugKotlin."
assert_contains "gradle log: prints the cause line" "$OUT_TXT" "Compilation error. See log for more details"
assert_not_contains "gradle log: drops the Try boilerplate" "$OUT_TXT" "* Try:"
assert_not_contains "gradle log: drops the Run with lines" "$OUT_TXT" "Run with --scan"
assert_not_contains "gradle log: drops the build summary" "$OUT_TXT" "BUILD FAILED in 5s"
assert_not_contains "gradle log: drops the configuration cache line" "$OUT_TXT" "Configuration cache entry stored."
assert_contains "gradle log: repeated in summary.txt" \
  "$(cat "$ROOT/build/verification/summary.txt")" "Compilation error. See log for more details"

new_case log-overall-line
WRAPPER_EXTRA='overall_log() {
  echo "some output"
  echo "OVERALL: PASS"
  echo "more output"
  echo "OVERALL: FAIL"
  return 1
}
VERIFY_TASKS=("checks|fn|overall_log")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
run_case checks
assert_eq "log OVERALL: the run fails" "1" "$RC"
assert_contains "log OVERALL: keeps other log lines" "$OUT_TXT" "some output"
assert_contains "log OVERALL: keeps later log lines" "$OUT_TXT" "more output"
assert_not_contains "log OVERALL: drops an OVERALL: PASS line from the run output" "$OUT_TXT" "OVERALL: PASS"
assert_eq "log OVERALL: the run output has only its own OVERALL: line" "1" \
  "$(printf '%s\n' "$OUT_TXT" | grep -c 'OVERALL:')"
assert_eq "log OVERALL: summary.txt has only its own OVERALL: line" "1" \
  "$(grep -c 'OVERALL:' "$ROOT/build/verification/summary.txt")"

new_case stale-xml
WRAPPER_EXTRA='write_fail() {
  mkdir -p mod-a/build/test-results/test
  cat >mod-a/build/test-results/test/TEST-fresh.xml <<XML
<testsuite><testcase name="freshTest" classname="Fresh"><failure message="from the first step"/></testcase></testsuite>
XML
  return 1
}
second_task() { echo second failure; return 1; }
VERIFY_TASKS=("first|fn|write_fail" "second|fn|second_task")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
mkdir -p "$ROOT/mod-a/build/test-results/test"
printf '<testsuite><testcase name="staleTest" classname="Stale"><failure message="from an earlier run"/></testcase></testsuite>\n' \
  >"$ROOT/mod-a/build/test-results/test/TEST-stale.xml"
touch -t 202001010000 "$ROOT/mod-a/build/test-results/test/TEST-stale.xml"
run_case first second
assert_eq "stale XML: the run fails" "1" "$RC"
assert_contains "XML written during the failing step is reported" "$OUT_TXT" "Fresh > freshTest"
assert_not_contains "an XML failure from an earlier run is not reported" "$OUT_TXT" "staleTest"
assert_eq "a test from an earlier step is not repeated for a later step" "1" \
  "$(grep -c 'freshTest' "$ROOT/build/verification/summary.txt")"
assert_contains "the later step falls back to its log" "$OUT_TXT" "second failure"

new_case failing-tests-cap
WRAPPER_EXTRA='many_fail() {
  mkdir -p mod-a/build/test-results/test
  {
    echo "<testsuite>"
    n=1
    while [ $n -le 12 ]; do
      if [ "$n" -eq 1 ]; then msg="$(printf "%0300d" 0)"; else msg="message $n"; fi
      printf "<testcase name=\"test%d\" classname=\"com.example.Many\"><failure message=\"%s\"/></testcase>\n" "$n" "$msg"
      n=$((n+1))
    done
    echo "</testsuite>"
  } >mod-a/build/test-results/test/TEST-many.xml
  return 1
}
VERIFY_TASKS=("many|fn|many_fail")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
run_case many
assert_eq "cap: the run fails" "1" "$RC"
assert_eq "cap: only ten failing tests are named" "10" \
  "$(grep -c 'com.example.Many' "$ROOT/build/verification/summary.txt")"
assert_contains "cap: the first test is named" "$OUT_TXT" "com.example.Many > test1:"
assert_contains "cap: the tenth test is named" "$OUT_TXT" "com.example.Many > test10: message 10"
assert_not_contains "cap: the eleventh test is left out" "$OUT_TXT" "test11"
assert_contains "cap: the summary says how many were left out" "$OUT_TXT" "… 2 more failing tests not shown"
assert_contains "cap: the message is truncated" "$OUT_TXT" "..."
zeros="$(printf '%0200d' 0)"
assert_not_contains "cap: a long message is cut, not printed whole" "$OUT_TXT" "$zeros"

# A file's time moves in ticks of a few milliseconds on Linux, so the files around a step's start can
# share one. Fifty tries, because a single one can straddle a tick and pass by luck.
M="$TMP/start-marker"
mkdir -p "$M"
MISSED=0
EARLIER=0
n=0
while [ "$n" -lt 50 ]; do
  : >"$M/before"
  verify__start_marker "$M/start"
  : >"$M/after"
  [ -n "$(find "$M/after" -newer "$M/start")" ] || MISSED=$((MISSED + 1))
  [ -z "$(find "$M/before" -newer "$M/start")" ] || EARLIER=$((EARLIER + 1))
  n=$((n + 1))
done
assert_eq "step start: a report written at once is newer" "0" "$MISSED"
assert_eq "step start: a report written just before is not newer" "0" "$EARLIER"

# ---- a task cannot end or move the run ------------------------------------
new_case isolation
WRAPPER_EXTRA='app_exit() { exit 7; }
app_cd() { cd /; echo moved; }
VERIFY_TASKS=("exiter|fn|app_exit" "shellexit|shell|exit 5" "mover|fn|app_cd" "after|gradle|afterTask")
VERIFY_OPT_IN=""; VERIFY_HEAVY=""; VERIFY_FLAGS=()'
write_wrapper
run_case
assert_eq "tasks that exit non-zero fail the run" "1" "$RC"
assert_contains "an exit inside an fn task does not end the run: later tasks ran" "$(gradle_log)" "afterTask"
assert_contains "…exit status is that task's FAIL" "$(grep -E '^  exiter ' "$ROOT/build/verification/summary.txt")" "FAIL"
assert_contains "an exit inside a shell task is that task's FAIL" "$(grep -E '^  shellexit ' "$ROOT/build/verification/summary.txt")" "FAIL"
assert_contains "a cd inside a task does not move the run (./gradlew still found)" "$(grep -E '^  after ' "$ROOT/build/verification/summary.txt")" "PASS"
assert_file "the run still finished: summary written" "$ROOT/build/verification/summary.txt"
assert_file "…and artifacts collated from the root" "$ROOT/build/verification/reports/mod-a/tests/index.html"

# ---- selection -------------------------------------------------------------
new_case list
run_case --list
assert_eq "--list exits 0" "0" "$RC"
assert_eq "--list prints every task name, opt-in included, in table order" \
  "ktlint
unit
shot
web
apk
tool
device" "$OUT_TXT"
assert_eq "--list runs nothing" "" "$(gradle_log)"

new_case help
run_case --help
assert_eq "--help exits 0" "0" "$RC"
assert_contains "--help prints the wrapper's header comment" "$OUT_TXT" "scripts/ci/verify.sh            # run everything"

new_case filter
run_case ktlint tool
assert_eq "named tasks run" "0" "$RC"
assert_contains "filter runs the named gradle task" "$(gradle_log)" "ktlintCheck"
assert_not_contains "filter leaves the others out" "$(gradle_log)" "test --continue"
assert_contains "filter runs the named shell task" "$OUT_TXT" "tool"

new_case unknown
run_case nosuchtask
assert_eq "unknown task exits 2" "2" "$RC"
assert_contains "unknown task is named" "$ERR_TXT" "unknown task: nosuchtask"
run_case --nosuchflag
assert_eq "unknown option exits 2" "2" "$RC"
assert_contains "unknown option is named" "$ERR_TXT" "unknown option: --nosuchflag"
assert_eq "nothing ran after a usage error" "" "$(gradle_log)"

new_case skipapps
export STUB_FAIL=""
run_case --skip-apps
assert_not_contains "--skip-apps leaves heavy tasks out" "$(gradle_log)" "assemble"
assert_contains "--skip-apps keeps the others" "$(gradle_log)" "ktlintCheck"
run_case --skip-apps apk
assert_eq "--skip-apps with only a heavy task selected has nothing to run" "2" "$RC"
assert_contains "…and says so" "$ERR_TXT" "no tasks selected"

new_case optin
run_case --web
assert_contains "--web enables the opt-in task" "$(gradle_log)" "webTask"
rm -f "$STUB_DIR/gradle.log"
run_case web
assert_eq "naming an opt-in task runs only it" "webTask --build-cache --console=plain" "$(gradle_log | sed 's/^gradlew //')"
rm -f "$STUB_DIR/gradle.log"
run_case --web --skip-apps
assert_not_contains "--skip-apps beats an opt-in heavy task" "$(gradle_log)" "webTask"
rm -f "$STUB_DIR/gradle.log"
run_case --web ktlint
assert_not_contains "an opt-in flag does not widen an explicit filter" "$(gradle_log)" "webTask"

# an app may clear the flags: bash 3.2 calls an empty array unbound under `set -u`
new_case no_gradle_flags
sed 's/^VERIFY_TASKS=(/VERIFY_GRADLE_FLAGS=()\
VERIFY_TASKS=(/' "$ROOT/scripts/ci/verify.sh" >"$TMP/wrapper" && cat "$TMP/wrapper" >"$ROOT/scripts/ci/verify.sh"
run_case ktlint
assert_eq "empty VERIFY_GRADLE_FLAGS" "0" "$RC"
assert_contains "empty VERIFY_GRADLE_FLAGS: the task still runs" "$(gradle_log)" "ktlintCheck --continue"
assert_not_contains "empty VERIFY_GRADLE_FLAGS: no flags added" "$(gradle_log)" "--build-cache"

new_case rerun
run_case --rerun ktlint
assert_contains "--rerun adds --rerun-tasks" "$(gradle_log)" "--rerun-tasks"
run_case --rerun-tasks ktlint
assert_eq "--rerun-tasks is an alias" "0" "$RC"

new_case hook
run_case --corpus
assert_eq "an option hook can reject its own usage" "2" "$RC"
assert_contains "…with its own message" "$ERR_TXT" "--corpus needs a directory"
run_case --corpus /data/corpus
assert_eq "an option hook consumes its argument" "0" "$RC"
assert_contains "a hook-enabled opt-in task runs" "$(cat "$ROOT/build/verification/logs/device.log")" "device on /data/corpus"
run_case device
assert_eq "naming a task whose validation fails exits 2" "2" "$RC"
assert_contains "validation message shown" "$ERR_TXT" "the device task needs --corpus"
run_case --corpus /data/corpus ktlint
assert_not_contains "a hook-enabled task is left out of an explicit filter" "$(cat "$ROOT/build/verification/summary.txt")" "device"

# ---- device tasks ----------------------------------------------------------
# The stubs the registered rows run: they write a result under build/perfbench-device/<axis>/ the
# way an app's device script does, and exit with $DEVICE_RC.
device_stubs() {
  mkdir -p "$ROOT/scripts/benchmark"
  local axis
  for axis in "$@"; do
    cat >"$ROOT/scripts/benchmark/device-$axis.sh" <<EOF
#!/usr/bin/env bash
mkdir -p build/perfbench-device/$axis/current/phone-arm64
echo '{}' >build/perfbench-device/$axis/current/phone-arm64/results-$axis.json
exit \${DEVICE_RC:-0}
EOF
    chmod +x "$ROOT/scripts/benchmark/device-$axis.sh"
  done
}

new_case device_tasks
device_stubs ui startup
WRAPPER_EXTRA='VERIFY_TASKS=("ktlint|gradle|ktlintCheck --continue")
VERIFY_OPT_IN=""
VERIFY_HEAVY=""
VERIFY_FLAGS=("--device-ui|device-ui")
verify_device_tasks ui startup'
write_wrapper
run_case --list
assert_eq "device tasks are listed in registration order" "ktlint
device-ui
device-startup" "$OUT_TXT"
run_case
assert_eq "a default run leaves the device tasks out" "0" "$RC"
assert_no_file "…and collects nothing for them" "$ROOT/build/verification/device-ui"
assert_not_contains "…and describes nothing for them" "$(cat "$ROOT/build/verification/summary.txt")" "device-ui/"
run_case --device-ui
assert_eq "the flag runs its axis" "0" "$RC"
assert_file "the axis's current results are collected" "$ROOT/build/verification/device-ui/phone-arm64/results-ui.json"
assert_no_file "the other axis is not collected" "$ROOT/build/verification/device-startup"
assert_contains "the summary describes the collected folder" \
  "$(cat "$ROOT/build/verification/summary.txt")" "on-device ui-axis result (only when selected)"

new_case device_tasks_are_opt_in_whatever_VERIFY_OPT_IN_says
device_stubs ui
WRAPPER_EXTRA='VERIFY_TASKS=("ktlint|gradle|ktlintCheck --continue")
verify_device_tasks ui
VERIFY_OPT_IN=""            # assigned after the call: the registry still keeps it opt-in
VERIFY_HEAVY=""
VERIFY_FLAGS=()'
write_wrapper
run_case
assert_eq "a registered device task stays opt-in" "0" "$RC"
assert_no_file "…and does not run" "$ROOT/build/verification/device-ui"
run_case device-ui
assert_file "naming it runs it" "$ROOT/build/verification/device-ui/phone-arm64/results-ui.json"

new_case device_tasks_skip_is_a_flag
device_stubs ui
WRAPPER_EXTRA='VERIFY_TASKS=("ktlint|gradle|ktlintCheck --continue")
VERIFY_OPT_IN=""
VERIFY_HEAVY=""
VERIFY_FLAGS=()
verify_device_tasks ui'
write_wrapper
export DEVICE_RC=3
run_case device-ui
unset DEVICE_RC
assert_eq "a device task exiting 3 does not fail the run" "0" "$RC"
assert_contains "…it is reported SKIP" "$(grep -E '^  device-ui ' "$ROOT/build/verification/summary.txt")" "SKIP"
assert_contains "…and warned about" "$(cat "$ROOT/build/verification/summary.txt")" "WARNING: device-ui was skipped"
export DEVICE_RC=1
run_case device-ui
unset DEVICE_RC
assert_eq "any other failure fails the run" "1" "$RC"
assert_contains "…and is reported FAIL" "$(grep -E '^  device-ui ' "$ROOT/build/verification/summary.txt")" "FAIL"

# An app whose wrapper takes a corpus: an fn row, and an option that takes an argument.
new_case device_tasks_fn_with_an_option
WRAPPER_EXTRA='VERIFY_TASKS=("ktlint|gradle|ktlintCheck --continue")
VERIFY_OPT_IN=""
VERIFY_HEAVY=""
VERIFY_FLAGS=()
CORPUS=""
VERIFY_DEVICE_KIND=fn
VERIFY_DEVICE_COMMAND="run_axis %s"
verify_device_tasks audio
run_axis() {
  echo "axis=$1 corpus=$CORPUS"
  mkdir -p "build/perfbench-device/$1/current/phone"
  echo "{}" >"build/perfbench-device/$1/current/phone/results-$1.json"
}
verify_option() {
  case "$1" in
    --corpus)
      [ $# -ge 2 ] || { echo "--corpus needs a directory" >&2; exit 2; }
      CORPUS="$2"; VERIFY_CONSUMED=2; verify_enable device-audio ;;
    *) return 1 ;;
  esac
}'
write_wrapper
run_case --corpus
assert_eq "the option still rejects its own usage" "2" "$RC"
assert_contains "…with its own message" "$ERR_TXT" "--corpus needs a directory"
run_case --corpus /data
assert_eq "an fn device task runs through the option" "0" "$RC"
assert_contains "the function got the axis and the option's value" \
  "$(cat "$ROOT/build/verification/logs/device-audio.log")" "axis=audio corpus=/data"
assert_file "its results are collected" "$ROOT/build/verification/device-audio/phone/results-audio.json"
run_case ktlint
assert_not_contains "a device task an explicit filter leaves out is not described" \
  "$(cat "$ROOT/build/verification/summary.txt")" "device-audio/"

# ---- the output guard, end to end -----------------------------------------
# The sentinel is what a missing guard would take with it; the stub rm records the attempt.
guard_case() { # name out-value
  new_case "g-$1"
  mkdir -p "$ROOT/build/verification" "$CASE_DIR/home/keep"
  echo keep >"$ROOT/keep.txt"
  echo keep >"$CASE_DIR/home/keep/f"
  ln -s "$ROOT" "$CASE_DIR/link-to-app"
  export VERIFY_OUT="$2"
  # HOME is the case's throwaway one for these runs.
  (
    cd "$ROOT" || exit 99
    HOME="$CASE_DIR/home" PATH="$CASE_DIR/bin:$PATH" /bin/bash scripts/ci/verify.sh ktlint
  ) >"$CASE_DIR/stdout" 2>"$CASE_DIR/stderr" </dev/null
  RC=$?
  ERR_TXT="$(cat "$CASE_DIR/stderr")"
  unset VERIFY_OUT
}
guard_refused_e2e() { # name out-value
  guard_case "$1" "$2"
  assert_eq "guard e2e [$1]: exit 2" "2" "$RC"
  assert_contains "guard e2e [$1]: says it refused" "$ERR_TXT" "refusing to use"
  assert_no_file "guard e2e [$1]: rm was never called" "$STUB_DIR/rm.log"
  assert_file "guard e2e [$1]: repo file survives" "$ROOT/keep.txt"
  assert_file "guard e2e [$1]: home file survives" "$CASE_DIR/home/keep/f"
  assert_eq "guard e2e [$1]: no task ran" "" "$(gradle_log)"
}
guard_refused_e2e root "/"
guard_refused_e2e dotslash "./"
guard_refused_e2e relative-dotdot ".."
guard_refused_e2e build-slash "build/"
guard_refused_e2e build-dotdot "build/../"
guard_refused_e2e absolute-root-trailing "$TMP/g-absolute-root-trailing/app/"
guard_refused_e2e absolute-ancestor "$TMP/g-absolute-ancestor"
guard_refused_e2e home "$TMP/g-home/home"
guard_refused_e2e home-trailing "$TMP/g-home-trailing/home/"
guard_refused_e2e symlinked-repo "$TMP/g-symlinked-repo/link-to-app"
# (An empty VERIFY_OUT means "unset": the default output is used, and the guard test above covers "".)

# A guard that refuses everything would also pass the above, so check that real output is replaced.
new_case g-allowed
mkdir -p "$ROOT/build/verification"
echo old >"$ROOT/build/verification/old.txt"
run_case ktlint
assert_eq "guard e2e: the default output is allowed" "0" "$RC"
assert_no_file "guard e2e: the previous output was wiped" "$ROOT/build/verification/old.txt"
assert_contains "guard e2e: …by the resolved path, after --," "$(cat "$STUB_DIR/rm.log")" "rm -rf -- $ROOT/build/verification"
export VERIFY_OUT="$CASE_DIR/elsewhere/out"
run_case ktlint
assert_eq "guard e2e: an absolute output elsewhere is allowed" "0" "$RC"
assert_file "guard e2e: …and written" "$CASE_DIR/elsewhere/out/summary.txt"
unset VERIFY_OUT

# A folder that is not ours is never wiped, end to end.
for victim in apps .git sage; do
  new_case "g-victim-$victim"
  mkdir -p "$ROOT/$victim"; echo precious >"$ROOT/$victim/f"
  export VERIFY_OUT="$victim"
  (cd "$ROOT" && HOME="$CASE_DIR/home" PATH="$CASE_DIR/bin:$PATH" /bin/bash scripts/ci/verify.sh ktlint) \
    >"$CASE_DIR/stdout" 2>"$CASE_DIR/stderr" </dev/null
  RC=$?; unset VERIFY_OUT
  assert_eq "wipe e2e [$victim]: exit 2" "2" "$RC"
  assert_contains "wipe e2e [$victim]: says why" "$(cat "$CASE_DIR/stderr")" "does not look like the output of an earlier run"
  assert_file "wipe e2e [$victim]: contents survive" "$ROOT/$victim/f"
  assert_no_file "wipe e2e [$victim]: rm was never called" "$STUB_DIR/rm.log"
done
new_case g-documents
mkdir -p "$CASE_DIR/home/Documents"; echo precious >"$CASE_DIR/home/Documents/f"
export VERIFY_OUT="$CASE_DIR/home/Documents"
(cd "$ROOT" && HOME="$CASE_DIR/home" PATH="$CASE_DIR/bin:$PATH" /bin/bash scripts/ci/verify.sh ktlint) \
  >"$CASE_DIR/stdout" 2>"$CASE_DIR/stderr" </dev/null
RC=$?; unset VERIFY_OUT
assert_eq "wipe e2e [home/Documents]: exit 2" "2" "$RC"
assert_file "wipe e2e [home/Documents]: contents survive" "$CASE_DIR/home/Documents/f"
assert_no_file "wipe e2e [home/Documents]: rm was never called" "$STUB_DIR/rm.log"

# The marker is written when the folder is created, so a run that dies midway is still ours.
new_case g-marker
run_case ktlint
assert_file "marker is written into the output folder" "$ROOT/build/verification/$VERIFY__MARKER"
new_case g-interrupted
export VERIFY_OUT="$CASE_DIR/out"
export STUB_KILL_PARENT=1
{ run_case ktlint; } 2>/dev/null   # the shell's own "Killed" notice is noise
unset STUB_KILL_PARENT
assert_eq "interrupted run: the wrapper was killed" "137" "$RC"
assert_file "interrupted run: marker already there" "$CASE_DIR/out/$VERIFY__MARKER"
assert_no_file "interrupted run: no summary was written" "$CASE_DIR/out/summary.txt"
run_case ktlint
assert_eq "interrupted run: the next run may wipe it" "0" "$RC"
assert_file "interrupted run: …and replaces it" "$CASE_DIR/out/summary.txt"
unset VERIFY_OUT

# Folders from the older scripts are recognised by their summary.
new_case g-older
mkdir -p "$ROOT/elsewhere/logs"
printf 'Verification summary — 2020-01-01 00:00:00\n' >"$ROOT/elsewhere/summary.txt"; echo old >"$ROOT/elsewhere/logs/x.log"
export VERIFY_OUT="elsewhere"
run_case ktlint
unset VERIFY_OUT
assert_eq "an older script's output folder is wiped and reused" "0" "$RC"
assert_no_file "…old logs gone" "$ROOT/elsewhere/logs/x.log"

# A value starting with `-` works: it is a directory, not an option, to rm and mkdir.
new_case g-dash
export VERIFY_OUT="-weird"
run_case ktlint
unset VERIFY_OUT
assert_eq "a VERIFY_OUT starting with - works" "0" "$RC"
assert_file "…and is written under the app root" "$ROOT/-weird/summary.txt"
assert_contains "…and rm is given -- before the path" "$(cat "$STUB_DIR/rm.log")" "rm -rf -- $ROOT/-weird"

# ---- submodule warnings ----------------------------------------------------
# A real throwaway repository with a real submodule, so the git calls are the ones that run.
git_quiet() { git "$@" >/dev/null 2>&1; }
sub_case() {
  new_case "$1"
  SUBORIGIN="$CASE_DIR/origin.git"
  SUBSRC="$CASE_DIR/src"
  git_quiet init -b main "$SUBSRC"
  echo one >"$SUBSRC/f"
  git_quiet -C "$SUBSRC" add f
  git_quiet -C "$SUBSRC" commit -m one
  git_quiet clone --bare "$SUBSRC" "$SUBORIGIN"
  git_quiet -C "$SUBSRC" remote add origin "$SUBORIGIN"
  # The submodule holds the library, as in a real app.
  rm_lib="$ROOT/sage"
  /bin/rm -rf "$rm_lib"
  mkdir -p "$SUBSRC/scripts"
  cp "$LIB" "$SUBSRC/scripts/verify-lib.sh"
  git_quiet -C "$SUBSRC" add scripts
  git_quiet -C "$SUBSRC" commit -m lib
  git_quiet -C "$SUBSRC" push origin main
  git_quiet init -b main "$ROOT"
  printf 'build/\n' >"$ROOT/.gitignore"
  git_quiet -C "$ROOT" -c protocol.file.allow=always submodule add "$SUBORIGIN" sage
  git_quiet -C "$ROOT" add -A
  git_quiet -C "$ROOT" commit -m app
}
warnings_of() { printf '%s\n' "$ERR_TXT" | grep '^warning:' || true; }

sub_case sub-clean
run_case ktlint
assert_eq "clean, pushed submodule: no warnings" "" "$(warnings_of)"
assert_eq "clean, pushed submodule: run passes" "0" "$RC"

sub_case sub-dirty
echo more >"$ROOT/sage/untracked"
run_case ktlint
assert_contains "dirty submodule warns" "$(warnings_of)" "sage submodule has uncommitted changes"
assert_eq "…without failing the run" "0" "$RC"
assert_contains "…and the warning lands in the summary" "$(cat "$ROOT/build/verification/summary.txt")" "WARNING: sage submodule has uncommitted changes"

sub_case sub-unpushed
echo two >"$ROOT/sage/g"
git_quiet -C "$ROOT/sage" add g
git_quiet -C "$ROOT/sage" commit -m local
run_case ktlint
assert_contains "unpushed submodule commit warns" "$(warnings_of)" "no remote branch contains"
assert_eq "…without failing the run" "0" "$RC"

sub_case sub-behind
echo three >"$SUBSRC/h"
git_quiet -C "$SUBSRC" add h
git_quiet -C "$SUBSRC" commit -m three
git_quiet -C "$SUBSRC" push origin main
git_quiet -C "$ROOT/sage" fetch origin
run_case ktlint
assert_contains "submodule behind its branch warns" "$(warnings_of)" "behind origin/main"
assert_contains "…and says how to update" "$(warnings_of)" "git submodule update --remote sage"

sub_case sub-uninit
git_quiet -C "$ROOT" submodule deinit -f sage
mkdir -p "$ROOT/sage/scripts"
cp "$LIB" "$ROOT/sage/scripts/verify-lib.sh"
run_case ktlint
assert_contains "uninitialised submodule warns" "$(warnings_of)" "sage submodule is not initialised"
assert_contains "…and says how to initialise it" "$(warnings_of)" "git submodule update --init --recursive"

sub_case sub-tree-dirty
echo x >"$ROOT/stray.txt"
run_case ktlint
assert_contains "uncommitted app changes warn" "$(warnings_of)" "working tree has uncommitted or untracked changes"

# ---- the pre-source check --------------------------------------------------
new_case precheck-missing
/bin/rm -rf "$ROOT/sage"
cat >"$ROOT/scripts/ci/after-marker.sh" <<'EOF'
EOF
WRAPPER_EXTRA='echo ran >"$ROOT/marker"'
write_wrapper
run_case
assert_eq "missing submodule: exit 2" "2" "$RC"
assert_contains "missing submodule: names the fix" "$ERR_TXT" "git submodule update --init --recursive"
assert_not_contains "missing submodule: no shell noise from sourcing a missing file" "$ERR_TXT" "No such file"
assert_not_contains "missing submodule: no 'command not found' from the library's functions" "$ERR_TXT" "command not found"
assert_no_file "missing submodule: nothing after the check ran" "$ROOT/marker"

new_case precheck-present
WRAPPER_EXTRA='echo ran >"$ROOT/marker"'
write_wrapper
run_case ktlint
assert_eq "present submodule: the wrapper goes on" "0" "$RC"
assert_file "present submodule: code after the check ran" "$ROOT/marker"
assert_eq "the documented snippet is not empty" "1" "$([ -n "$(precheck_snippet)" ] && echo 1 || echo 0)"

# ---- bash 3.2 --------------------------------------------------------------
# The whole file runs under /bin/bash; this just records which bash that was, and that the library
# source avoids what 3.2 lacks.
for pat in 'declare -A' 'mapfile' 'readarray' 'local -n' '\${[A-Za-z_]*,,}' '\${[A-Za-z_]*\^\^}' 'realpath' 'readlink -f' ';&'; do
  if grep -n -e "$pat" "$LIB" | grep -v '^[0-9]*:[[:space:]]*#' >/dev/null; then bad "library uses '$pat', which bash 3.2 or macOS lacks"; else ok; fi
done

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
