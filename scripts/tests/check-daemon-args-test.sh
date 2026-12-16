#!/usr/bin/env bash
#
# check-daemon-args-test.sh — tests for scripts/check-daemon-args.sh, against throwaway directories and
# git repositories built in a temp directory. No build, no device, no network.
#
# Covers: a matching app (both with the script's SAGE checkout and with `sage/` inside the app), a
# missing key, a different value, spaces around `=`/`:` with comments and last-occurrence-wins, a
# `-Pkotlin.daemon.jvmargs` and `-Dorg.gradle.jvmargs` override in a tracked `scripts/ci/x.sh`, the
# override forms in `.yml`, `Makefile`, `-D org.gradle.jvmargs`, `--project-prop`, `--system-prop`,
# `kotlin.daemon.jvm.options`, `kotlinDaemonJvmArgs`/`kotlinDaemonJvmArguments` in a `.kts` and a `.kt`
# `withArguments(...)`, running with no `<root>` from a subdirectory (uses the git top level), the same
# text inside the `sage/` submodule path (ignored), a TestKit-style `org.gradle.jvmargs=` line in tracked
# `.kts`/`.kt` sources (ignored), a non-git root (note, exit 0), a missing key in SAGE's own file,
# running inside a SAGE-like root with no `sage/` (compares the file with itself, and excludes the
# check's own file), usage errors (2), and `--help`.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/check-daemon-args-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
EXEC_SCRIPT="$SCRIPTS/check-daemon-args.sh"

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

if [ ! -f "$EXEC_SCRIPT" ]; then
  echo "FAIL: script not found: $EXEC_SCRIPT" >&2
  exit 1
fi

PROPS_OK='org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC
kotlin.daemon.jvmargs=-Xmx4g -XX:+UseParallelGC'

# A SAGE-like checkout: the script in scripts/, the canonical property lines, tracked in git (so its own
# file exercises the self-exclusion in the command-line scan).
SAGE="$TMP/sage"
mkdir -p "$SAGE/scripts"
cp "$EXEC_SCRIPT" "$SAGE/scripts/check-daemon-args.sh"
{
  printf '%s\n' "# SAGE daemon args fixture"
  printf '%s\n' '! another comment style'
  printf '%s\n' 'org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'
  printf '%s\n' 'kotlin.daemon.jvmargs=-Xmx4g -XX:+UseParallelGC'
  printf '%s\n' 'org.gradle.parallel=true'
} > "$SAGE/gradle.properties"
git -C "$SAGE" init -q
git -C "$SAGE" add -A

# Runs a script in a directory, capturing stdout, stderr and the exit status.
OUT=""
ERR=""
RC=0
run_script() {
  local script="$1" dir="$2"
  shift 2
  local out err
  out="$(cd "$dir" && /bin/bash "$script" "$@" 2>"$TMP/stderr")"
  RC=$?
  err="$(cat "$TMP/stderr")"
  OUT="$out"
  ERR="$err"
}
run_sage() { run_script "$SAGE/scripts/check-daemon-args.sh" "$@"; }

# A directory that is a git repository with the given gradle.properties contents.
new_repo() { # <dir> <properties-file>
  mkdir -p "$1"
  cp "$2" "$1/gradle.properties"
  git -C "$1" init -q
}

# ---- a matching app, invoked through its sage/ submodule -------------------
APP="$TMP/app"
mkdir -p "$APP/sage/scripts" "$APP/scripts/ci"
cp "$EXEC_SCRIPT" "$APP/sage/scripts/check-daemon-args.sh"
cp "$SAGE/gradle.properties" "$APP/sage/gradle.properties"
cp "$SAGE/gradle.properties" "$APP/gradle.properties"
printf '#!/usr/bin/env bash\necho build\n' > "$APP/scripts/ci/build.sh"
git -C "$APP" init -q
git -C "$APP" add -A
run_script "$APP/sage/scripts/check-daemon-args.sh" "$APP"
assert_eq "matching app exits 0" "0" "$RC"
assert_contains "matching app prints the OK line" "$OUT" "daemon args: OK"

# Explicit --sage pointing at a separate SAGE checkout, root given as an argument.
EXPLICIT="$TMP/explicit"
new_repo "$EXPLICIT" "$SAGE/gradle.properties"
git -C "$EXPLICIT" add -A
run_sage "$TMP" --sage "$SAGE" "$EXPLICIT"
assert_eq "explicit --sage and root: exit 0" "0" "$RC"
assert_contains "explicit --sage and root: OK line" "$OUT" "daemon args: OK"

# With no <root>, a subdirectory defaults to the repository's top level.
mkdir -p "$APP/lib"
run_script "$APP/sage/scripts/check-daemon-args.sh" "$APP/lib"
assert_eq "matching app from a subdirectory exits 0" "0" "$RC"
assert_contains "matching app from a subdirectory prints OK" "$OUT" "daemon args: OK"

# ---- missing key -----------------------------------------------------------
MISSING="$TMP/missing"
mkdir -p "$MISSING"
printf '%s\n' 'org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC' > "$MISSING/gradle.properties"
git -C "$MISSING" init -q
git -C "$MISSING" add -A
run_sage "$MISSING" --sage "$SAGE"
assert_eq "missing key exits 1" "1" "$RC"
assert_contains "missing key names the file" "$OUT" "$MISSING/gradle.properties"
assert_contains "missing key names the key" "$OUT" "kotlin.daemon.jvmargs"
assert_contains "missing key says it is missing" "$OUT" "missing"
assert_contains "missing key gives the expected value" "$OUT" "-Xmx4g -XX:+UseParallelGC"
assert_contains "missing key says to copy from SAGE" "$OUT" "copy the line from SAGE's gradle.properties"

# ---- different value -------------------------------------------------------
DIFF="$TMP/diff"
mkdir -p "$DIFF"
{
  printf '%s\n' 'org.gradle.jvmargs=-Xmx6g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'
  printf '%s\n' 'kotlin.daemon.jvmargs=-Xmx4g -XX:+UseParallelGC'
} > "$DIFF/gradle.properties"
git -C "$DIFF" init -q
git -C "$DIFF" add -A
run_sage "$DIFF" --sage "$SAGE"
assert_eq "different value exits 1" "1" "$RC"
assert_contains "different value names the file" "$OUT" "$DIFF/gradle.properties"
assert_contains "different value names the key" "$OUT" "org.gradle.jvmargs"
assert_contains "different value shows the found value" "$OUT" "-Xmx6g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"
assert_contains "different value shows the expected value" "$OUT" "-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"
assert_contains "different value says to copy from SAGE" "$OUT" "copy the line from SAGE's gradle.properties"

# ---- spaces around = and :, comments, trailing whitespace, last wins -------
SPACED="$TMP/spaced"
mkdir -p "$SPACED"
{
  printf '%s\n' '# a comment line'
  printf '%s\n' '! a bang comment line'
  printf '%s\n' 'org.gradle.jvmargs=-Xmx1g'
  printf '%s\n' 'org.gradle.jvmargs = -Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC   '
  printf '%s\n' 'kotlin.daemon.jvmargs : -Xmx4g -XX:+UseParallelGC'
} > "$SPACED/gradle.properties"
git -C "$SPACED" init -q
git -C "$SPACED" add -A
run_sage "$SPACED" --sage "$SAGE"
assert_eq "spaces, comments and last-wins parse" "0" "$RC"
assert_contains "spaces, comments and last-wins OK line" "$OUT" "daemon args: OK"

LAST_WRONG="$TMP/last-wrong"
mkdir -p "$LAST_WRONG"
{
  printf '%s\n' 'org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC'
  printf '%s\n' 'kotlin.daemon.jvmargs=-Xmx4g -XX:+UseParallelGC'
  printf '%s\n' 'kotlin.daemon.jvmargs=-Xmx6g -XX:+UseParallelGC'
} > "$LAST_WRONG/gradle.properties"
git -C "$LAST_WRONG" init -q
git -C "$LAST_WRONG" add -A
run_sage "$LAST_WRONG" --sage "$SAGE"
assert_eq "a later wrong value wins" "1" "$RC"
assert_contains "a later wrong value is reported as found" "$OUT" "-Xmx6g -XX:+UseParallelGC"

# ---- a command-line override in a tracked script ---------------------------
OVERRIDE="$TMP/override"
new_repo "$OVERRIDE" "$SAGE/gradle.properties"
mkdir -p "$OVERRIDE/scripts/ci"
{
  printf '%s\n' '#!/usr/bin/env bash'
  printf '%s\n' './gradlew -Pkotlin.daemon.jvmargs=-Xmx6g test'
  printf '%s\n' './gradlew -Dorg.gradle.jvmargs=-Xmx2g help'
} > "$OVERRIDE/scripts/ci/x.sh"
git -C "$OVERRIDE" add -A
run_sage "$OVERRIDE" --sage "$SAGE"
assert_eq "tracked command-line override exits 1" "1" "$RC"
assert_contains "override prints path:line: text for -P" "$OUT" "scripts/ci/x.sh:2: ./gradlew -Pkotlin.daemon.jvmargs=-Xmx6g test"
assert_contains "override prints path:line: text for -D" "$OUT" "scripts/ci/x.sh:3: ./gradlew -Dorg.gradle.jvmargs=-Xmx2g help"

# ---- every other override form, run from a subdirectory ---------------------
FORMS="$TMP/forms"
new_repo "$FORMS" "$SAGE/gradle.properties"
mkdir -p "$FORMS/.github/workflows" "$FORMS/scripts" "$FORMS/src/test/kotlin"
printf '%s\n' 'run: ./gradlew -Dorg.gradle.jvmargs=-Xmx6g test' > "$FORMS/.github/workflows/ci.yml"
printf '%s\n' './gradlew --system-prop kotlin.daemon.jvmargs=-Xmx6g test' > "$FORMS/Makefile"
printf '%s\n' './gradlew -D org.gradle.jvmargs=-Xmx6g test' > "$FORMS/scripts/space.sh"
printf '%s\n' './gradlew --project-prop kotlin.daemon.jvmargs=-Xmx6g test' > "$FORMS/scripts/project.sh"
printf '%s\n' './gradlew -Dkotlin.daemon.jvm.options=-Xmx6g test' > "$FORMS/scripts/options.sh"
{
  printf '%s\n' 'kotlin {'
  printf '%s\n' '    kotlinDaemonJvmArgs = listOf("-Xmx6g")'
  printf '%s\n' '    kotlinDaemonJvmArguments = listOf("-Xmx6g")'
  printf '%s\n' '}'
} > "$FORMS/build.gradle.kts"
{
  printf '%s\n' 'fun test() {'
  printf '%s\n' '    withArguments("-Dorg.gradle.jvmargs=-Xmx1g")'
  printf '%s\n' '}'
} > "$FORMS/src/test/kotlin/Foo.kt"
git -C "$FORMS" add -A
# Run from a subdirectory: no <root>, so the git top level must be used.
run_sage "$FORMS/scripts" --sage "$SAGE"
FORMS_SUBDIR_OUT="$OUT"
assert_eq "override forms exit 1" "1" "$RC"
assert_contains ".yml override" "$OUT" ".github/workflows/ci.yml:1: run: ./gradlew -Dorg.gradle.jvmargs=-Xmx6g test"
assert_contains "Makefile override" "$OUT" "Makefile:1: ./gradlew --system-prop kotlin.daemon.jvmargs=-Xmx6g test"
assert_contains "-D with a space" "$OUT" "scripts/space.sh:1: ./gradlew -D org.gradle.jvmargs=-Xmx6g test"
assert_contains "--project-prop override" "$OUT" "scripts/project.sh:1: ./gradlew --project-prop kotlin.daemon.jvmargs=-Xmx6g test"
assert_contains "kotlin.daemon.jvm.options override" "$OUT" "scripts/options.sh:1: ./gradlew -Dkotlin.daemon.jvm.options=-Xmx6g test"
assert_contains "kotlinDaemonJvmArgs in a .kts" "$OUT" "build.gradle.kts:2:     kotlinDaemonJvmArgs = listOf(\"-Xmx6g\")"
assert_contains "kotlinDaemonJvmArguments in a .kts" "$OUT" "build.gradle.kts:3:     kotlinDaemonJvmArguments = listOf(\"-Xmx6g\")"
assert_contains ".kt withArguments" "$OUT" "src/test/kotlin/Foo.kt:2:     withArguments(\"-Dorg.gradle.jvmargs=-Xmx1g\")"
run_sage "$FORMS" --sage "$SAGE"
assert_eq "subdirectory scan matches the root scan" "$OUT" "$FORMS_SUBDIR_OUT"

# ---- the same text under the sage/ submodule path is ignored ---------------
SUBMOD="$TMP/submod"
new_repo "$SUBMOD" "$SAGE/gradle.properties"
mkdir -p "$SUBMOD/sage/scripts/ci"
cp "$SAGE/gradle.properties" "$SUBMOD/sage/gradle.properties"
printf '%s\n' './gradlew -Pkotlin.daemon.jvmargs=-Xmx6g test' > "$SUBMOD/sage/scripts/ci/x.sh"
git -C "$SUBMOD" add -A
run_script "$SAGE/scripts/check-daemon-args.sh" "$SUBMOD"
# Default --sage: $SUBMOD/sage holds a gradle.properties, so the app's submodule is authoritative.
assert_eq "override under sage/ is ignored" "0" "$RC"
assert_not_contains "override under sage/ is not reported" "$OUT" "sage/scripts/ci/x.sh"

# ---- TestKit-style fixture line in tracked .kts and .kt sources is ignored --
TESTKIT="$TMP/testkit"
new_repo "$TESTKIT" "$SAGE/gradle.properties"
mkdir -p "$TESTKIT/sage-build-logic/src/test/kotlin"
{
  printf '%s\n' 'val fixture = """'
  printf '%s\n' 'org.gradle.jvmargs=-Xmx3g'
  printf '%s\n' '"""'
  printf '%s\n' 'fun writeFixture() = write("gradle.properties", "org.gradle.jvmargs=-Xmx3g")'
} > "$TESTKIT/build.gradle.kts"
printf '%s\n' 'val fixture = "org.gradle.jvmargs=-Xmx3g"' \
  > "$TESTKIT/sage-build-logic/src/test/kotlin/LintTest.kt"
git -C "$TESTKIT" add -A
run_sage "$TESTKIT" --sage "$SAGE"
assert_eq "TestKit-style property line in .kts/.kt exits 0" "0" "$RC"
assert_contains "TestKit-style property line prints OK" "$OUT" "daemon args: OK"

# ---- missing key in SAGE's own file ----------------------------------------
SAGE_MISSING="$TMP/sage-missing"
mkdir -p "$SAGE_MISSING"
printf '%s\n' 'org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC' > "$SAGE_MISSING/gradle.properties"
run_sage "$APP" --sage "$SAGE_MISSING"
assert_eq "missing key in SAGE exits 1" "1" "$RC"
assert_contains "missing key in SAGE names SAGE's file" "$OUT" "$SAGE_MISSING/gradle.properties"
assert_contains "missing key in SAGE names the key" "$OUT" "kotlin.daemon.jvmargs"

# ---- inside a SAGE-like root with no sage/: compares the file with itself ---
run_script "$SAGE/scripts/check-daemon-args.sh" "$SAGE"
assert_eq "inside SAGE itself exits 0" "0" "$RC"
assert_contains "inside SAGE itself prints OK" "$OUT" "daemon args: OK"

# ---- a root that is not a git repository -----------------------------------
PLAIN="$TMP/plain"
mkdir -p "$PLAIN"
cp "$SAGE/gradle.properties" "$PLAIN/gradle.properties"
run_sage "$PLAIN" --sage "$SAGE"
assert_eq "non-git root exits 0" "0" "$RC"
assert_contains "non-git root notes the skipped scan" "$ERR" "not a git repository"
assert_contains "non-git root prints OK" "$OUT" "daemon args: OK"

# ---- usage errors and --help ----------------------------------------------
run_sage "$APP" --nonsense
assert_eq "unknown option is a usage error" "2" "$RC"
run_sage "$APP" --sage
assert_eq "--sage without a directory is a usage error" "2" "$RC"
run_script "$SAGE/scripts/check-daemon-args.sh" "$TMP" "$APP" "$APP"
assert_eq "two roots are a usage error" "2" "$RC"
run_script "$SAGE/scripts/check-daemon-args.sh" "$TMP" "$TMP/no-such-dir"
assert_eq "a missing root is a usage error" "2" "$RC"
run_sage "$APP" --help
assert_eq "--help exits 0" "0" "$RC"
assert_contains "--help prints the usage" "$OUT$ERR" "usage: scripts/check-daemon-args.sh"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
