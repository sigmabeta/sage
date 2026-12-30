#!/usr/bin/env bash
#
# check-desktop-image-test.sh — tests for scripts/check-desktop-image.sh, with a fake app launcher, a fake Xvfb and a fake
# java (scripts/tests/stubs/desktop-image). No window, no build, no network. The link step's own cases use the real JDK
# and small jars made here. Typing (DriveInput.java) is tested with a real window when Xvfb is installed.
#
# Covers: a passing app and its files; its throwaway home, environment, JVM options and arguments; a crash, no window, a
# flat window, an app that ends early, linkage errors at the start and swallowed ones; a display that is slow to start or
# ends early; --input that changes the screen, changes nothing or fails; a baseline that looks alike, looks different or
# fails itself; classes that don't link with and without a baseline; processes stopped after a pass, a failure and a
# signal; missing Xvfb and usage errors.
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

# ---- how the display starts ------------------------------------------------
FAKE_XVFB=slow-number check "$GOOD"
assert_eq "a display that is slow to finish its number: the app passes" 0 "$RC"
assert_eq "a display that is slow to finish its number: it could write all of it" "" "$(cat "$TMP/out/display.log")"
assert_stopped "a display that is slow to finish its number" 2
for mode in no-number half-number; do
  FAKE_XVFB="$mode" check "$GOOD"
  assert_eq "a display that ends early ($mode) is no verdict on the app" 2 "$RC"
  assert_contains "a display that ends early ($mode) says so" "$OUT" "Xvfb did not start, see $TMP/out/display.log"
  assert_stopped "a display that ends early ($mode)" 1
done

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

# Mistakes are found before anything is sent, so these need no display.
mistake() { # <label> <steps> <message>
  local said
  said="$("$REAL_JAVA" "$(dirname "$SCRIPT")/lib/desktop-image/DriveInput.java" "$2" 2>&1)"
  assert_eq "$1 fails" 1 "$?"
  assert_eq "$1 says why" "$3" "$said"
}
mistake "a character no key types" 'click 1,1; type naïve' "can't type 'ï', only the printable ASCII characters: type naïve"
mistake "a lone backslash" 'type a\b' 'a \ to type is written \\, and a ; is written \;: type a\b'
mistake "an unknown step" 'jump' "unknown step: jump"
mistake "an unknown key" 'key NOPE' "not a valid step: key NOPE"
mistake "a click without a position" 'click 5' "not a valid step: click 5"

# Every printable ASCII character through a real display, read back from a real text field.
if command -v Xvfb >/dev/null 2>&1; then
  ASCII=' !"#$%&'"'"'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\]^_`abcdefghijklmnopqrstuvwxyz{|}~ '
  ESCAPED="$(printf '%s' "$ASCII" | sed 's/[;\\]/\\&/g')"
  mkdir -p "$TMP/typing/bin" "$TMP/typing/lib/app"
  printf '#!/bin/sh\nexec "%s" "%s" "%s"\n' "$REAL_JAVA" "$STUBS/TextField.java" "$TMP/typed" > "$TMP/typing/bin/app"
  chmod +x "$TMP/typing/bin/app"
  OUT="$(PATH="$JDK:$PATH" /bin/bash "$SCRIPT" --out "$TMP/out" --settle 2 --input "click 600,10; type $ESCAPED; wait 1" "$TMP/typing" 2>&1)"
  TYPING_RC=$?
  # The app's own error comes first, because a gate's summary shows only the start of a failure.
  [ "$TYPING_RC" -eq 0 ] || OUT="$(grep -v '^Picked up JAVA_TOOL_OPTIONS' "$TMP/out/app.log"
    printf '%s\n' "$OUT" "-- display.log"
    cat "$TMP/out/display.log")"
  assert_eq "typing into a real window passes: $OUT" 0 "$TYPING_RC"
  assert_eq "every printable ASCII character arrives" "$ASCII" "$(cat "$TMP/typed" 2>/dev/null)"
else
  echo "Xvfb is not installed: typing into a real window was not tested"
fi

# ---- the baseline's screen -------------------------------------------------
check --baseline "$GOOD" "$GOOD"
assert_eq "an app that looks like its baseline passes" 0 "$RC"
assert_stopped "a run with a baseline" 4
check --baseline "$GOOD" "$(image half half)"
assert_eq "an app that looks different fails" 1 "$RC"
assert_contains "an app that looks different says so" "$OUT" "differs from the baseline's"
assert_contains "the difference is a share of the window" "$OUT" "50.000% of the window"
check --baseline "$GOOD" --input 'click 1,1' "$(image error-line error-line)"
assert_eq "one short line of text after the input fails" 1 "$RC"
assert_contains "the pixels that differ are counted" "$OUT" "screens: 1112 pixels, 0.139% of the window, differ from the baseline, all within 139x8 at 548,308"
assert_file "the pixels that differ are drawn" "$TMP/out/difference.png"
check --baseline "$GOOD" --input 'click 1,1' "$(image caret caret)"
assert_eq "a caret passes" 0 "$RC"
assert_contains "a difference that passes is printed too" "$OUT" "screens: 48 pixels, 0.006% of the window, differ"
check --baseline "$GOOD" --input 'click 1,1' --tolerance 0 "$TMP/caret"
assert_eq "--tolerance 0 allows no difference" 1 "$RC"
check --baseline "$(image small-good small-good)" --input 'click 1,1' "$(image small-caret small-caret)"
assert_eq "a caret in a small window passes" 0 "$RC"
assert_contains "a caret in a small window is a larger share" "$OUT" "screens: 48 pixels, 0.020% of the window, differ"
check --baseline "$GOOD" --input 'click 1,1' --tolerance 0.2 "$TMP/error-line"
assert_eq "--tolerance allows more" 0 "$RC"
check --baseline "$TMP/crash" "$GOOD"
assert_eq "a baseline that fails fails the check" 1 "$RC"
assert_contains "a baseline that fails is named" "$OUT" "the unshrunk app failed too"

# ---- the baseline's log ----------------------------------------------------
logs() { # <name> <log>: an image that logs it, printed. {image} and {home} stand for its own folders
  mkdir -p "$TMP/$1/app/lib/app"
  printf '%s\n' "$2" > "$TMP/$1/app/lib/app/log"
  image "$1" "logs-$1"
}
HANDLED='12:00:01 WARN Caused by: java.lang.ClassNotFoundException: optional.Thing
java.lang.UnsatisfiedLinkError: Can'"'"'t load library: {image}/lib/libx.so
java.lang.ExceptionInInitializerError
	at a.B.<clinit>(B.kt:1)
java.lang.VerifyError: Bad return type
Exception Details:
  Location:
    a/B.c()V @1: areturn
2026-12-23 12:00:01.250 [pool-7] could not load optional.Thing (ClassNotFoundException)
could not start optional.Service (NoClassDefFoundError)
	at a.Loader.load(Loader.kt:1)
java.lang.ServiceConfigurationError: a.Service: a.Service@0x1b2c in {image}/lib/app/a-1.0-ee12f7d4c62b70fc37ee34f4e175369.jar'
BEFORE="$(logs before "$HANDLED")"
SAME="${HANDLED//12:00:01/12:00:09}"
SAME="${SAME/.250 [pool-7]/.7 [pool-12]}"
SAME="${SAME/0x1b2c/0x3d4e}"
SAME="${SAME/ee12f7d4c62b70fc37ee34f4e175369/41a5e9a2f2c9affb9d9ab254be5a984f}"
check --baseline "$BEFORE" "$(logs same "$SAME")"
assert_eq "errors the unshrunk app logs too pass" 0 "$RC"
assert_contains "they are noted" "$OUT" "note: the unshrunk app logs this too: java.lang.ClassNotFoundException: optional.Thing"
check "$TMP/same"
assert_eq "without a baseline they fail" 1 "$RC"
new_error() { # <label> <from> <to>
  check --baseline "$BEFORE" "$(logs new "${HANDLED/$2/$3}")"
  assert_eq "$1 fails" 1 "$RC"
  assert_contains "$1 is named" "$OUT" "$4"
}
new_error "the same exception about another class" optional.Thing removed.Thing "ClassNotFoundException: removed.Thing"
new_error "another exception about the same class" ClassNotFoundException NoClassDefFoundError "NoClassDefFoundError: optional.Thing"
new_error "an exception without a message from another place" 'a.B.<clinit>' 'a.C.<clinit>' "ExceptionInInitializerError"
new_error "a class named before the exception" 'load optional.Thing (' 'load com.app.Database (' "could not load com.app.Database"
new_error "a class named before the exception and its place" optional.Service com.app.Service "could not start com.app.Service"
new_error "the same message about another jar" a-1.0- b-1.0- "ServiceConfigurationError"
new_error "bad bytecode in another class" 'a/B.c()V' 'a/D.c()V' "VerifyError: Bad return type"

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

# What each image says about the same class, UsesHelper; the plain one always lacks Missing.
mkdir -p "$TMP/other" "$TMP/plain-classes"
echo 'class UsesHelper extends Missing {}' > "$TMP/other/UsesHelper.java"
"$JDK/javac" -cp "$TMP/classes" -d "$TMP/plain-classes" "$TMP/other/UsesHelper.java" || bad "the other class compiles"
"$JDK/jar" cf "$PLAIN/app/lib/app/app.jar" -C "$TMP/plain-classes" UsesHelper.class
printf 'not a class' > "$TMP/classes/UsesHelper.class"
jar_of "$BROKEN" UsesHelper.class UsesMissing.class
check --baseline "$PLAIN" "$BROKEN"
assert_eq "invalid bytecode fails although the baseline's class misses an optional one" 1 "$RC"
assert_contains "that bytecode is named" "$OUT" "UsesHelper: java.lang.ClassFormatError"
jar_of "$PLAIN" UsesHelper.class UsesMissing.class
check --baseline "$PLAIN" "$BROKEN"
assert_eq "a class that is just as invalid in the baseline passes" 0 "$RC"

# The JVM's message holds the id of the class loader, which another jar on the classpath is enough to change.
mkdir -p "$TMP/access/p" "$TMP/access/q" "$TMP/access-classes"
echo 'package q; public class Base {}' > "$TMP/access/q/Base.java"
echo 'package p; public class Sub extends q.Base {}' > "$TMP/access/p/Sub.java"
"$JDK/javac" -d "$TMP/access-classes" "$TMP"/access/*/*.java || bad "the classes with access compile"
echo 'package q; class Base {}' > "$TMP/access/q/Base.java"
"$JDK/javac" -d "$TMP/access-classes" "$TMP/access/q/Base.java" || bad "the class without access compiles"
"$JDK/jar" cf "$PLAIN/app/lib/app/app.jar" -C "$TMP/access-classes" .
cp "$PLAIN/app/lib/app/app.jar" "$BROKEN/app/lib/app/app.jar"
"$JDK/jar" cf "$BROKEN/app/lib/app/other.jar" -C "$TMP/access" p/Sub.java
check --baseline "$PLAIN" "$BROKEN"
rm "$BROKEN/app/lib/app/other.jar"
loader() { sed -n 's/.*URLClassLoader \(@[0-9a-f]*\).*/\1/p' "$TMP/out/$1"; }
if [ "$(loader links.txt)" != "$(loader baseline-links.txt)" ]; then ok; else bad "the ids differ"; fi
assert_contains "the message holds an id" "$(cat "$TMP/out/links.txt")" "URLClassLoader @"
assert_eq "the same linkage error with another id passes: $OUT" 0 "$RC"

# A failure to link counts even when the app can't then be checked.
jar_of "$BROKEN" Helper.class UsesMissing.class
check --env INPUT=fail --input 'jump' "$BROKEN"
assert_eq "a class that doesn't link wins over input that can't be sent" 1 "$RC"
assert_contains "the class is named" "$OUT" "Helper: java.lang.ClassFormatError"
assert_contains "the input is named too" "$OUT" "the --input steps failed"

# A class that is only there for newer JDKs, up to this one.
mkdir -p "$TMP/versions/META-INF/versions/11" "$TMP/versions/META-INF/versions/99"
printf 'not a class' > "$TMP/versions/META-INF/versions/11/Newer.class"
printf 'not a class' > "$TMP/versions/META-INF/versions/99/Future.class"
printf 'Multi-Release: true\n' > "$TMP/manifest"
"$JDK/jar" cfm "$BROKEN/app/lib/app/app.jar" "$TMP/manifest" -C "$TMP/versions" META-INF/versions
check "$BROKEN"
assert_eq "a class for newer JDKs is linked" 1 "$RC"
assert_contains "a class for newer JDKs is named" "$OUT" "1 classes do not link:"$'\n'"  Newer: java.lang.ClassFormatError"

LINK=hang check --tool-timeout 1 "$GOOD"
assert_eq "linking that never ends is no verdict on the app" 2 "$RC"
assert_contains "linking that never ends says so" "$OUT" "linking the classes took longer than 1 seconds"
assert_stopped "linking that never ends" 3
unset LINK
check --tool-timeout 1 --env INPUT=hang --input 'click 1,1; wait 1' "$GOOD"
assert_eq "input that never ends is no verdict on the app" 2 "$RC"
assert_contains "input that never ends says so, with its own waits added" "$OUT" "the --input steps took longer than 2 seconds"
assert_stopped "input that never ends" 3

# ---- a signal --------------------------------------------------------------
assert_cleaned() { # <label>: the folder that held the app's home is gone
  local home
  home="$(sed -n 's/^home \([^ ]*\) .*/\1/p' "$TMP/out/app.log")"
  if [ -n "$home" ] && [ ! -e "$(dirname "$home")" ]; then ok; else bad "$1: its folder is still there: '$home'"; fi
}
: > "$FAKE_PIDS"
PATH="$STUBS:$PATH" /bin/bash "$SCRIPT" --out "$TMP/out" --settle 60 --env "FAKE_PIDS=$FAKE_PIDS" "$(image slow-stop slow-stop)" >"$TMP/signal.log" 2>&1 &
CHECK=$!
for _ in $(seq 100); do grep -qs 'window: content' "$TMP/signal.log" && break; sleep 0.1; done
kill -TERM "$CHECK"
# The app needs a second to stop, so these arrive during the clean-up.
for _ in 1 2 3 4; do sleep 0.1; kill -INT "$CHECK" 2>/dev/null; done
wait "$CHECK"
assert_eq "a check stopped twice reports the first signal" 143 "$?"
assert_stopped "a check stopped twice" 2
assert_cleaned "a check stopped twice"

# A signal at the worst moments: when the folder or a process exists and the script doesn't know it yet.
cat > "$TMP/signal_at.py" <<'PY'
import importlib.util, os, signal, subprocess, sys, tempfile
sys.dont_write_bytecode = True
moment, folder, script = sys.argv[1:4]
spec = importlib.util.spec_from_file_location("check", script)
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)
make, start = tempfile.mkdtemp, subprocess.Popen

def mkdtemp(**options):
    made = make(dir=folder, **options)
    if moment == "folder":
        os.kill(os.getpid(), signal.SIGTERM)
    return made

class Popen(start):
    def __init__(self, command, **options):
        super().__init__(command, **options)
        if moment == os.path.basename(command[0]):
            with open(os.environ["FAKE_PIDS"], "a") as f:
                f.write(f"{self.pid}\n")
            os.kill(os.getpid(), signal.SIGTERM)

tempfile.mkdtemp, subprocess.Popen = mkdtemp, Popen
sys.argv = [script] + sys.argv[4:]
sys.exit(check.main())
PY
for moment in folder Xvfb app java; do
  : > "$FAKE_PIDS"
  mkdir -p "$TMP/work-$moment"
  PATH="$STUBS:$PATH" "$PYTHON" -I "$TMP/signal_at.py" "$moment" "$TMP/work-$moment" "$(dirname "$SCRIPT")/lib/desktop-image/check.py" \
    --out "$TMP/out" --settle 60 --env "FAKE_PIDS=$FAKE_PIDS" "$GOOD" >/dev/null 2>&1
  assert_eq "a signal just after the $moment: exit code" 143 "$?"
  assert_eq "a signal just after the $moment: nothing is left" "" "$(ls "$TMP/work-$moment")"
  while read -r pid; do
    if kill -0 "$pid" 2>/dev/null; then bad "a signal just after the $moment: process $pid still runs"; kill -9 "$pid"; else ok; fi
  done < "$FAKE_PIDS"
done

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
mkdir -p "$TMP/several"
cp -R "$GOOD/app" "$TMP/several/one"
cp -R "$GOOD/app" "$TMP/several/two"
check "$TMP/several"
assert_eq "a folder with several app images is a usage error" 2 "$RC"
assert_contains "the images are named" "$OUT" "several app images in $TMP/several: one, two"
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
