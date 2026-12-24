#!/usr/bin/env bash
#
# check-desktop-image-test.sh — tests for scripts/check-desktop-image.sh, with a fake app launcher, a fake Xvfb and a fake
# java (scripts/tests/stubs/desktop-image). No window, no build, no network. The link step's own cases use the real JDK
# and small jars made here. Sending real input (DriveInput.java) needs a real display and is not covered.
#
# Covers: a passing app and its files; its throwaway home, environment, JVM options and arguments; a crash, no window, a
# flat window, an app that ends early, linkage errors at the start and swallowed ones; --input that changes the screen,
# changes nothing or fails; a baseline that looks alike, looks different or fails itself; classes that don't link with
# and without a baseline; processes stopped after a pass, a failure and a signal; missing Xvfb and usage errors.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/check-desktop-image-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPT="$(cd "$HERE/.." && pwd)/check-desktop-image.sh"
STUBS="$HERE/stubs/desktop-image"

TMP="$(mktemp -d)"
trap '/bin/rm -rf "$TMP"' EXIT
if [ -n "${JAVA_HOME:-}" ]; then JDK="$JAVA_HOME/bin"; else JDK="$(dirname "$(command -v java)")"; fi
export REAL_JAVA="$JDK/java" FAKE_PIDS="$TMP/pids" WAYLAND_DISPLAY=wayland-real DISPLAY=:real
unset JAVA_HOME
PYTHON="$(command -v python3)"

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_file() { if [ -s "$2" ]; then ok; else bad "$1: no file $2"; fi; }

# The app gets a clean environment, so the fake launcher learns where to note its process through --env.
OUT=""
RC=0
check() {
  : > "$FAKE_PIDS"
  OUT="$(PATH="$STUBS:$PATH" /bin/bash "$SCRIPT" --out "$TMP/out" --settle 0.8 --timeout 3 --env "FAKE_PIDS=$FAKE_PIDS" "$@" 2>&1)"
  RC=$?
}
assert_stopped() { # <label> <how many processes ran>
  local pid ran=0
  while read -r pid; do
    ran=$((ran + 1))
    if kill -0 "$pid" 2>/dev/null; then bad "$1: process $pid still runs"; kill -9 "$pid"; else ok; fi
  done < "$FAKE_PIDS"
  assert_eq "$1: processes that ran" "$2" "$ran"
}

image() { # <name> <mode>: a fake app image, printed
  mkdir -p "$TMP/$1/app/bin" "$TMP/$1/app/lib/app"
  cp "$STUBS/launcher" "$TMP/$1/app/bin/app"
  echo "$2" > "$TMP/$1/app/lib/app/mode"
  echo "$TMP/$1"
}
GOOD="$(image good good)"

# ---- an app that works -----------------------------------------------------
check --java-option '-Dstate={home}/state' --env 'EXTRA={home}/extra' --arg --verbose "$GOOD"
assert_eq "a working app passes" 0 "$RC"
assert_contains "a working app says so" "$OUT" "check-desktop-image: PASS"
assert_file "a screenshot is saved" "$TMP/out/window.png"
LOG="$(cat "$TMP/out/app.log")"
APP_HOME="$(printf '%s\n' "$LOG" | sed -n 's/^home \([^ ]*\) .*/\1/p')"
if [ -n "$APP_HOME" ] && [ "$APP_HOME" != "$HOME" ] && [ ! -e "$APP_HOME" ]; then ok; else bad "the home is a throwaway one: '$APP_HOME'"; fi
assert_contains "the display is the private one" "$LOG" "display :99"
assert_contains "the JVM keeps to the throwaway home" "$LOG" "-Duser.home=$APP_HOME "
assert_contains "a JVM option is passed" "$LOG" "-Dstate=$APP_HOME/state"
assert_contains "an environment variable is passed" "$LOG" "extra $APP_HOME/extra"
assert_contains "an argument with a dash is passed" "$LOG" "arguments ['--verbose']"
assert_contains "the caller's display is not" "$LOG" "wayland None"
assert_stopped "a pass" 2

# ---- apps that don't -------------------------------------------------------
fails() { # <label> <mode> <message> [options]
  local label="$1" mode="$2" message="$3"
  shift 3
  check "$@" "$(image "$mode" "$mode")"
  assert_eq "$label fails" 1 "$RC"
  assert_contains "$label says why" "$OUT" "$message"
  assert_stopped "$label" 2
}
fails "a crash" crash "ended before it drew anything, with exit code 7"
fails "no window" no-window "no window with content after 3 seconds"
fails "a flat window" flat "no window with content after 3 seconds"
assert_file "a failure saves a screenshot too" "$TMP/out/window.png"
fails "an app that ends early" ends "the app ended by itself with exit code 0"
fails "a linkage error at the start" linkage-at-start "java.lang.VerifyError: Bad return type"
fails "a swallowed linkage error" swallowed "java.lang.UnsatisfiedLinkError"

# ---- input -----------------------------------------------------------------
check --input 'click 1,1' "$GOOD"
assert_eq "input that changes the screen passes" 0 "$RC"
assert_file "the screen after the input is saved" "$TMP/out/after-input.png"
check --env INPUT=none --input 'click 1,1' "$GOOD"
assert_eq "input that changes nothing fails" 1 "$RC"
assert_contains "input that changes nothing says so" "$OUT" "changed nothing on the screen"
check --env INPUT=fail --input 'jump' "$GOOD"
assert_eq "input that can't be sent is no verdict on the app" 2 "$RC"
assert_stopped "input that can't be sent" 2

# ---- the baseline's screen -------------------------------------------------
check --baseline "$GOOD" "$GOOD"
assert_eq "an app that looks like its baseline passes" 0 "$RC"
assert_stopped "a run with a baseline" 4
check --baseline "$GOOD" "$(image half half)"
assert_eq "an app that looks different fails" 1 "$RC"
assert_contains "an app that looks different says so" "$OUT" "differs from the baseline's by"
check --baseline "$TMP/crash" "$GOOD"
assert_eq "a baseline that fails fails the check" 1 "$RC"
assert_contains "a baseline that fails is named" "$OUT" "the unshrunk app failed too"

# ---- linking ---------------------------------------------------------------
mkdir -p "$TMP/src" "$TMP/classes"
echo 'class Missing {}' > "$TMP/src/Missing.java"
echo 'class Helper {}' > "$TMP/src/Helper.java"
echo 'class UsesHelper extends Helper {}' > "$TMP/src/UsesHelper.java"
echo 'class UsesMissing extends Missing {}' > "$TMP/src/UsesMissing.java"
"$JDK/javac" -d "$TMP/classes" "$TMP"/src/*.java || bad "the test's classes compile"
jar_of() { "$JDK/jar" cf "$1/app/lib/app/app.jar" -C "$TMP/classes" "$2" -C "$TMP/classes" "$3" ${4:+-C "$TMP/classes" "$4"}; }
PLAIN="$(image plain good)"
SHRUNK="$(image shrunk good)"
BROKEN="$(image broken good)"
jar_of "$PLAIN" UsesMissing.class UsesHelper.class Helper.class
jar_of "$SHRUNK" UsesMissing.class Helper.class
jar_of "$BROKEN" UsesMissing.class UsesHelper.class
export LINK=1
check --baseline "$PLAIN" "$SHRUNK"
assert_eq "a class whose dependency the baseline lacks too passes" 0 "$RC"
check --baseline "$PLAIN" "$BROKEN"
assert_eq "a class whose dependency was removed fails" 1 "$RC"
assert_contains "the class and what it misses are named" "$OUT" "UsesHelper: NoClassDefFoundError Helper"
case "$OUT" in *"UsesMissing:"*) bad "a class the baseline can't link either is not reported" ;; *) ok ;; esac
check "$BROKEN"
assert_eq "without a baseline missing classes don't fail" 0 "$RC"
assert_contains "without a baseline they are listed" "$(cat "$TMP/out/links.txt")" "UsesHelper"
printf 'not a class' > "$TMP/classes/Helper.class"
jar_of "$BROKEN" UsesMissing.class Helper.class
check "$BROKEN"
assert_eq "invalid bytecode fails without a baseline too" 1 "$RC"
assert_contains "invalid bytecode is named" "$OUT" "Helper: java.lang.ClassFormatError"
unset LINK

# ---- a signal --------------------------------------------------------------
: > "$FAKE_PIDS"
PATH="$STUBS:$PATH" /bin/bash "$SCRIPT" --out "$TMP/out" --settle 60 --env "FAKE_PIDS=$FAKE_PIDS" "$GOOD" >/dev/null 2>&1 &
CHECK=$!
for _ in $(seq 100); do [ "$(wc -l < "$FAKE_PIDS")" -ge 2 ] && break; sleep 0.1; done
kill -TERM "$CHECK"
wait "$CHECK"
assert_eq "a stopped check reports the signal" 143 "$?"
assert_stopped "a stopped check" 2

# ---- missing tools and usage -----------------------------------------------
mkdir -p "$TMP/bin"
for tool in dirname readlink; do ln -s "$(command -v "$tool")" "$TMP/bin/$tool"; done
printf '#!/bin/sh\nexec "%s" "$@"\n' "$PYTHON" > "$TMP/bin/python3"
chmod +x "$TMP/bin/python3"
OUT="$(PATH="$TMP/bin" /bin/bash "$SCRIPT" --out "$TMP/out" "$GOOD" 2>&1)"
assert_eq "without Xvfb the exit code is its own" 3 "$?"
assert_contains "without Xvfb it says so" "$OUT" "Xvfb is not installed"
check "$TMP/src"
assert_eq "a folder that is no app image is a usage error" 2 "$RC"
check --java-option '-Da=b c' "$GOOD"
assert_eq "a JVM option with a space is a usage error" 2 "$RC"
check --env NAME "$GOOD"
assert_eq "a variable without a value is a usage error" 2 "$RC"
check
assert_eq "no image is a usage error" 2 "$RC"
OUT="$(/bin/bash "$SCRIPT" --help)"
assert_eq "--help exits 0" 0 "$?"
assert_contains "--help prints the usage" "$OUT" "scripts/check-desktop-image.sh --out <dir>"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
