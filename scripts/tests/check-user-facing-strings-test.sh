#!/usr/bin/env bash
#
# check-user-facing-strings-test.sh — tests for scripts/check-user-facing-strings.sh, against a
# throwaway git repository built in a temp directory. No build, no device, no network.
#
# The scratch app has one file per shape the check has to get right: a literal, a resource
# expression, a multiline call, a string template, a raw string, a `)` inside the message, a
# commented-out call, `UpdateTitle`'s title and subtitle, `SnackbarActionDetails`' label, and files
# in each excluded place (test source set, screenshot module, build directory, vendored SAGE). It
# also covers an untracked file, a path that merely contains `src/main`, the `--include` override,
# the two environment overrides, `--string-id-type`, `--list-files`, `--help`, running from a
# subdirectory (the app root is the checkout's top), and the exit codes. It also covers
# `--self-test`: a passing run, temp-dir cleanup, and a copy with one broken expectation exiting 1
# (on `--self-test` and on the default invocation) without touching unrelated files.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/check-user-facing-strings-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
SCRIPT="$SCRIPTS/check-user-facing-strings.sh"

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

if [ ! -f "$SCRIPT" ]; then
  echo "FAIL: script not found: $SCRIPT" >&2
  exit 1
fi

APP="$TMP/app"
mkdir -p "$APP"
git -C "$APP" init -q

# Writes a file, creating its directories. `write <path> <<'EOF' ... EOF`.
write() {
  local path="$APP/$1"
  mkdir -p "$(dirname "$path")"
  cat >"$path"
}

write lib/src/commonMain/kotlin/demo/Literal.kt <<'EOF'
package demo

fun literal() {
    emit(ShowSnackbar("Saved"))
}
EOF

write lib/src/commonMain/kotlin/demo/Resource.kt <<'EOF'
package demo

fun resource() {
    emit(ShowSnackbar(stringProvider.getString(AppStringId.SAVED)))
    emit(ShowSnackbar(message = summary, withDismissAction = true, source = "Home"))
    // Material's own lower-case helper is not the SAGE event.
    snackbarHostState.showSnackbar("Material")
}
EOF

write lib/src/commonMain/kotlin/demo/Multiline.kt <<'EOF'
package demo

fun multiline() {
    emit(
        ShowSnackbar(
            "Two lines",
            withDismissAction = true,
            source = "Home",
        )
    )
}
EOF

write lib/src/commonMain/kotlin/demo/Template.kt <<'EOF'
package demo

fun template(name: String) {
    emit(ShowSnackbar("Saved $name"))
}
EOF

write lib/src/commonMain/kotlin/demo/Raw.kt <<'EOF'
package demo

fun raw() {
    emit(ShowSnackbar("""Saved raw"""))
}
EOF

write lib/src/commonMain/kotlin/demo/Parens.kt <<'EOF'
package demo

fun parens() {
    emit(demo.SageEvent.ShowSnackbar("Done (for now)"))
}
EOF

write lib/src/commonMain/kotlin/demo/ParenOnNextLine.kt <<'EOF'
package demo

fun parenOnNextLine() {
    emit(
        ShowSnackbar
            ("Library cleared.")
    )
}
EOF

write lib/src/commonMain/kotlin/demo/NamedOnNewline.kt <<'EOF'
package demo

fun namedOnNewline() {
    emit(
        ShowSnackbar(
            message = "Saved",
            withDismissAction = true,
            source = "Home",
        )
    )
    emit(
        UpdateTitle(
            title = "Home",
            subtitle = null,
        )
    )
}
EOF

write lib/src/commonMain/kotlin/demo/Title.kt <<'EOF'
package demo

fun title(title: String, subtitle: String?) {
    emit(UpdateTitle(title = "Home", subtitle = null))
    emit(UpdateTitle("Home"))
    emit(UpdateTitle(title = title, subtitle = subtitle))
}
EOF

write lib/src/commonMain/kotlin/demo/ActionLabel.kt <<'EOF'
package demo

fun actionLabel(sink: ActionSink) {
    emit(
        ShowSnackbar(
            message = summary,
            actionDetails = SnackbarActionDetails(sink, Undo, clickActionLabel = "Undo"),
        )
    )
}
EOF

write lib/src/commonMain/kotlin/demo/Comments.kt <<'EOF'
package demo

fun commented() {
    // emit(ShowSnackbar("Saved"))
    emit(ShowSnackbar(stringProvider.getString(AppStringId.SAVED)))
}
EOF

write lib/src/commonTest/kotlin/demo/TestLiteral.kt <<'EOF'
package demo

fun testLiteral() {
    emit(ShowSnackbar("Saved"))
}
EOF

write screenshot/src/main/kotlin/demo/Shot.kt <<'EOF'
package demo

fun shot() {
    emit(ShowSnackbar("Saved"))
}
EOF

write build/src/main/kotlin/demo/Gen.kt <<'EOF'
package demo

fun gen() {
    emit(ShowSnackbar("Saved"))
}
EOF

write sage/src/main/kotlin/demo/Vendored.kt <<'EOF'
package demo

fun vendored() {
    emit(ShowSnackbar("Saved"))
}
EOF

# A path that merely contains `src/main`, but not as a directory: not a main source set.
write notsrc/main/kotlin/demo/Sneaky.kt <<'EOF'
package demo

fun sneaky() {
    emit(ShowSnackbar("Saved"))
}
EOF

git -C "$APP" add -A

# Untracked but not ignored: caught before commit, like a new file in a working tree.
write lib/src/commonMain/kotlin/demo/Untracked.kt <<'EOF'
package demo

fun untracked() {
    emit(ShowSnackbar("Saved"))
}
EOF

# Runs the script in $APP (or the directory given), capturing stdout, stderr and the exit status.
OUT=""
ERR=""
RC=0
run_in() {
  local dir="$1"
  shift
  local out err
  out="$(cd "$dir" && /bin/bash "$SCRIPT" "$@" 2>"$TMP/stderr")"
  RC=$?
  err="$(cat "$TMP/stderr")"
  OUT="$out"
  ERR="$err"
}
run() { run_in "$APP" "$@"; }

count_for() { printf '%s\n' "$OUT" | grep -c "^$1:" || true; }

# ---- the whole app ---------------------------------------------------------
run
assert_eq "findings exit non-zero" "1" "$RC"
assert_contains "the summary counts the findings" "$ERR" "12 hardcoded user-facing string(s)"
assert_eq "literal" "1" "$(count_for lib/src/commonMain/kotlin/demo/Literal.kt)"
assert_eq "resource expression" "0" "$(count_for lib/src/commonMain/kotlin/demo/Resource.kt)"
assert_eq "multiline call" "1" "$(count_for lib/src/commonMain/kotlin/demo/Multiline.kt)"
assert_eq "string template" "1" "$(count_for lib/src/commonMain/kotlin/demo/Template.kt)"
assert_eq "raw string" "1" "$(count_for lib/src/commonMain/kotlin/demo/Raw.kt)"
assert_eq "a ) inside the message does not end the call" "1" "$(count_for lib/src/commonMain/kotlin/demo/Parens.kt)"
assert_eq "open paren on the next line" "1" "$(count_for lib/src/commonMain/kotlin/demo/ParenOnNextLine.kt)"
assert_eq "UpdateTitle's named title and positional title" "2" "$(count_for lib/src/commonMain/kotlin/demo/Title.kt)"
assert_eq "ShowSnackbar and UpdateTitle named args on their own lines" "2" "$(count_for lib/src/commonMain/kotlin/demo/NamedOnNewline.kt)"
assert_contains "the named-on-newline ShowSnackbar message is caught" "$OUT" "the message argument is a hardcoded literal"
assert_contains "the named-on-newline UpdateTitle title is caught" "$OUT" "the title argument is a hardcoded literal"
assert_eq "SnackbarActionDetails' label" "1" "$(count_for lib/src/commonMain/kotlin/demo/ActionLabel.kt)"
assert_eq "commented-out call and lower-case helper" "0" "$(count_for lib/src/commonMain/kotlin/demo/Comments.kt)"
assert_eq "test source set excluded" "0" "$(count_for lib/src/commonTest/kotlin/demo/TestLiteral.kt)"
assert_eq "screenshot module excluded" "0" "$(count_for screenshot/src/main/kotlin/demo/Shot.kt)"
assert_eq "build directory excluded" "0" "$(count_for build/src/main/kotlin/demo/Gen.kt)"
assert_eq "vendored sage/ excluded" "0" "$(count_for sage/src/main/kotlin/demo/Vendored.kt)"
assert_eq "a path that merely contains src/main" "0" "$(count_for notsrc/main/kotlin/demo/Sneaky.kt)"
assert_eq "untracked file is caught" "1" "$(count_for lib/src/commonMain/kotlin/demo/Untracked.kt)"

assert_eq "the multiline call reports the call's line" "1" \
  "$(printf '%s\n' "$OUT" | grep -c '^lib/src/commonMain/kotlin/demo/Multiline.kt:5:' || true)"
assert_eq "the paren-on-next-line call reports the call's line" "1" \
  "$(printf '%s\n' "$OUT" | grep -c '^lib/src/commonMain/kotlin/demo/ParenOnNextLine.kt:5:' || true)"
assert_contains "the report names the call" "$OUT" 'ShowSnackbar("Two lines", withDismissAction = true, source = "Home",)'
assert_contains "the report says why" "$OUT" "the snackbar message is a hardcoded literal"
assert_eq "every line is file:line: ..." "0" \
  "$(printf '%s\n' "$OUT" | grep -c -v '^[^:]*\.kt:[0-9][0-9]*: ' || true)"
assert_eq "sorted by path then line" "$(printf '%s\n' "$OUT" | cut -d: -f1-2)" \
  "$(printf '%s\n' "$OUT" | cut -d: -f1-2 | LC_ALL=C sort -t: -k1,1 -k2,2n)"

# ---- the app root is the checkout's top ------------------------------------
run_in "$APP/lib"
assert_eq "run from a subdirectory: same exit" "1" "$RC"
assert_eq "run from a subdirectory: same findings" "$(cd "$APP" && /bin/bash "$SCRIPT" 2>/dev/null)" "$OUT"

# ---- from inside an app's sage/ submodule: scans the app, not SAGE -----------
# Build a real app with SAGE as a submodule, a literal in the app, and no
# violation in SAGE. Run the submodule's own copy of the script from inside
# sage/scripts/ — the way an app calls it — and confirm the check finds the
# app's violation.
g() { git -c protocol.file.allow=always -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }
SAGE_ORIGIN="$TMP/sage-origin.git"
SAGE_SRC="$TMP/sage-src"
APP_WITH_SAGE="$TMP/app-with-sage"
g init -q --bare "$SAGE_ORIGIN"
g init -q "$SAGE_SRC"
mkdir -p "$SAGE_SRC/scripts"
cp -p "$SCRIPTS"/*.sh "$SAGE_SRC/scripts/"
cp -Rp "$SCRIPTS/lib" "$SAGE_SRC/scripts/"
mkdir -p "$SAGE_SRC/build-logic/src/main/kotlin/demo"  # a Kotlin source in SAGE's own main
printf 'package demo\nfun clean() {}\n' >"$SAGE_SRC/build-logic/src/main/kotlin/demo/Safe.kt"
g -C "$SAGE_SRC" add -A
g -C "$SAGE_SRC" commit -qm sage
g -C "$SAGE_SRC" remote add origin "$SAGE_ORIGIN"
g -C "$SAGE_SRC" push -q origin main 2>/dev/null

g init -q "$APP_WITH_SAGE"
g -C "$APP_WITH_SAGE" submodule add -q "$SAGE_ORIGIN" sage 2>/dev/null
mkdir -p "$APP_WITH_SAGE/lib/src/commonMain/kotlin/demo"
printf 'package demo\nfun literal() {\n    emit(ShowSnackbar("Saved"))\n}\n' \
  >"$APP_WITH_SAGE/lib/src/commonMain/kotlin/demo/Lit.kt"
g -C "$APP_WITH_SAGE" add -A
g -C "$APP_WITH_SAGE" commit -qm app
# Run the submodule's own copy from inside sage/scripts/ — the way an app calls it.
# Use an inline run: run_in always uses the workspace $SCRIPT, but an app runs
# its own copy of the script in the submodule.
dir="$APP_WITH_SAGE/sage/scripts"
out="$(cd "$dir" && /bin/bash "$dir/check-user-facing-strings.sh" 2>"$TMP/stderr")"
RC=$?
err="$(cat "$TMP/stderr")"
OUT="$out"
ERR="$err"
assert_eq "from inside sage/: finds the app's violation" "1" "$RC"
assert_eq "from inside sage/: scans the app, not SAGE" "1" "$(printf '%s\n' "$OUT" | wc -l | tr -d ' ')"
assert_contains "from inside sage/: reports the app's file" "$OUT" "lib/src/commonMain/kotlin/demo/Lit.kt"

# ---- options ---------------------------------------------------------------
run --string-id-type DemoStringId
assert_contains "--string-id-type names the type" "$OUT" "add a DemoStringId value in strings-*.xml"

run --include 'lib/src/commonMain/kotlin/demo/T*.kt'
assert_eq "--include replaces the defaults" "3" "$(printf '%s\n' "$OUT" | wc -l | tr -d ' ')"
assert_eq "--include skips the files it does not match" "0" "$(count_for lib/src/commonMain/kotlin/demo/Literal.kt)"

run --exclude '*/commonMain/*'
assert_eq "--exclude skips matching files" "0" "$(count_for lib/src/commonMain/kotlin/demo/Literal.kt)"

run --list-files
assert_eq "--list-files exits 0" "0" "$RC"
assert_contains "--list-files lists a scanned file" "$OUT" "lib/src/commonMain/kotlin/demo/Literal.kt"
assert_not_contains "--list-files lists no excluded file" "$OUT" "TestLiteral.kt"

run --help
assert_eq "--help exits 0" "0" "$RC"
assert_contains "--help prints the usage" "$OUT$ERR" "usage: scripts/check-user-facing-strings.sh"

run --nonsense
assert_eq "an unknown option is a usage error" "2" "$RC"

# ---- environment overrides -------------------------------------------------
OUT="$(cd "$APP" && CHECK_USER_FACING_STRINGS_INCLUDE='lib/src/commonMain/kotlin/demo/T*.kt' /bin/bash "$SCRIPT" 2>/dev/null)"
assert_eq "CHECK_USER_FACING_STRINGS_INCLUDE replaces the defaults" "3" \
  "$(printf '%s\n' "$OUT" | grep -c . || true)"
OUT="$(cd "$APP" && CHECK_USER_FACING_STRINGS_EXCLUDE='*/commonMain/*' /bin/bash "$SCRIPT" 2>/dev/null)"
assert_eq "CHECK_USER_FACING_STRINGS_EXCLUDE skips matching files" "0" \
  "$(printf '%s\n' "$OUT" | grep -c . || true)"

# ---- a clean app -----------------------------------------------------------
CLEAN="$TMP/clean"
mkdir -p "$CLEAN/lib/src/commonMain/kotlin"
printf 'package demo\n\nfun clean() {\n    emit(ShowSnackbar(stringProvider.getString(AppStringId.SAVED)))\n}\n' \
  >"$CLEAN/lib/src/commonMain/kotlin/Clean.kt"
git -C "$CLEAN" init -q
git -C "$CLEAN" add -A
run_in "$CLEAN"
assert_eq "a clean app exits 0" "0" "$RC"
assert_eq "a clean app prints nothing" "" "$OUT"

# ---- self-test -------------------------------------------------------------
SELF_TMP="$TMP/selftest-tmp"
mkdir -p "$SELF_TMP"
out="$(cd "$APP" && TMPDIR="$SELF_TMP" /bin/bash "$SCRIPT" --self-test 2>"$TMP/stderr")"
RC=$?
err="$(cat "$TMP/stderr")"
assert_eq "--self-test exits 0" "0" "$RC"
assert_contains "--self-test reports its result" "$out" "check-user-facing-strings: self-test OK"
assert_contains "--self-test covers the paren-on-next-line case" "$out" "open paren on the next line (flagged)"
assert_eq "--self-test leaves no temp files" "0" "$(ls -A "$SELF_TMP" | wc -l | tr -d ' ')"

# A copy with one expectation flipped must fail loudly, clean up its own temp dir, and leave
# unrelated files in the temp root alone.
BROKEN="$TMP/broken-script"
mkdir -p "$BROKEN/lib"
cp -Rp "$SCRIPTS/lib/." "$BROKEN/lib/"
sed 's#expect "positional literal" src/commonMain/kotlin/Positional.kt hit#expect "positional literal" src/commonMain/kotlin/Positional.kt clean#' \
  "$SCRIPT" >"$BROKEN/check-user-facing-strings.sh"
touch "$SELF_TMP/keep-me"
out="$(cd "$APP" && TMPDIR="$SELF_TMP" /bin/bash "$BROKEN/check-user-facing-strings.sh" --self-test 2>"$TMP/stderr")"
RC=$?
err="$(cat "$TMP/stderr")"
assert_eq "a broken self-test expectation exits 1" "1" "$RC"
assert_contains "a broken self-test expectation says why" "$err" "FAIL positional literal: expected clean, got:"
assert_contains "a broken self-test expectation summarises the failure" "$err" "self-test FAILED (1 of 16 case(s))"
assert_eq "a broken self-test leaves no temp files" "1" "$(ls -A "$SELF_TMP" | wc -l | tr -d ' ')"
assert_contains "a broken self-test leaves unrelated files alone" "$(ls -A "$SELF_TMP")" "keep-me"

# The default invocation runs the self-test first, so the same broken copy fails on a clean app.
out="$(cd "$CLEAN" && TMPDIR="$SELF_TMP" /bin/bash "$BROKEN/check-user-facing-strings.sh" 2>"$TMP/stderr")"
RC=$?
err="$(cat "$TMP/stderr")"
assert_eq "default invocation runs the self-test" "1" "$RC"
assert_contains "default invocation reports the self-test failure" "$err" "self-test FAILED"

# ---- not a git repository --------------------------------------------------
PLAIN="$TMP/plain"
mkdir -p "$PLAIN"
run_in "$PLAIN"
assert_eq "outside git is a usage error" "2" "$RC"
assert_contains "outside git says why" "$ERR" "not inside a git repository"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
